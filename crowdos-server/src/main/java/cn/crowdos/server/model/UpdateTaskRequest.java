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
 * Partial update payload for online editing of an active non-settled task via
 * {@code PUT /api/v1/tasks/{id}}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class UpdateTaskRequest {

    private String title;
    private String description;
    private Double rewardPool;
    private Double geofenceMeters;
    private Integer minSubmissions;
    private Integer slaMinutes;
    private Boolean openForClaim;
    private Boolean requireWatermark;
    private Boolean requireSecondReview;
    private String verificationMode;
    private String minWorkerTier;
    private List<String> requiredSkills;
    private List<String> annotationLabels;
    private Double latitude;
    private Double longitude;

    public UpdateTaskRequest() {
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

    public Double getRewardPool() {
        return rewardPool;
    }

    public void setRewardPool(Double rewardPool) {
        this.rewardPool = rewardPool;
    }

    public Double getGeofenceMeters() {
        return geofenceMeters;
    }

    public void setGeofenceMeters(Double geofenceMeters) {
        this.geofenceMeters = geofenceMeters;
    }

    public Integer getMinSubmissions() {
        return minSubmissions;
    }

    public void setMinSubmissions(Integer minSubmissions) {
        this.minSubmissions = minSubmissions;
    }

    public Integer getSlaMinutes() {
        return slaMinutes;
    }

    public void setSlaMinutes(Integer slaMinutes) {
        this.slaMinutes = slaMinutes;
    }

    public Boolean getOpenForClaim() {
        return openForClaim;
    }

    public void setOpenForClaim(Boolean openForClaim) {
        this.openForClaim = openForClaim;
    }

    public Boolean getRequireWatermark() {
        return requireWatermark;
    }

    public void setRequireWatermark(Boolean requireWatermark) {
        this.requireWatermark = requireWatermark;
    }

    public Boolean getRequireSecondReview() {
        return requireSecondReview;
    }

    public void setRequireSecondReview(Boolean requireSecondReview) {
        this.requireSecondReview = requireSecondReview;
    }

    public String getVerificationMode() {
        return verificationMode;
    }

    public void setVerificationMode(String verificationMode) {
        this.verificationMode = verificationMode;
    }

    public String getMinWorkerTier() {
        return minWorkerTier;
    }

    public void setMinWorkerTier(String minWorkerTier) {
        this.minWorkerTier = minWorkerTier;
    }

    public List<String> getRequiredSkills() {
        return requiredSkills;
    }

    public void setRequiredSkills(List<String> requiredSkills) {
        this.requiredSkills = requiredSkills == null ? null : new ArrayList<>(requiredSkills);
    }

    public List<String> getAnnotationLabels() {
        return annotationLabels;
    }

    public void setAnnotationLabels(List<String> annotationLabels) {
        this.annotationLabels = annotationLabels == null ? null : new ArrayList<>(annotationLabels);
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
}
