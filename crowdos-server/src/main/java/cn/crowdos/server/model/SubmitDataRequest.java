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
 * imitations under the License.
 */
package cn.crowdos.server.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Request DTO for submitting a task sensing result via {@code POST /api/v1/tasks/{taskId}/submissions}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SubmitDataRequest {

    private String participantId;
    private Double numericValue;
    private String categoryValue;
    private String payload;
    private Boolean autoEvaluate = Boolean.TRUE;
    private String evaluationMethod = "truth-discovery";
    private String mediaId;
    private Double submittedX;
    private Double submittedY;
    private Double submittedLat;
    private Double submittedLng;

    public SubmitDataRequest() {
    }

    public String getParticipantId() {
        return participantId;
    }

    public void setParticipantId(String participantId) {
        this.participantId = participantId;
    }

    public Double getNumericValue() {
        return numericValue;
    }

    public void setNumericValue(Double numericValue) {
        this.numericValue = numericValue;
    }

    public String getCategoryValue() {
        return categoryValue;
    }

    public void setCategoryValue(String categoryValue) {
        this.categoryValue = categoryValue;
    }

    public String getPayload() {
        return payload;
    }

    public void setPayload(String payload) {
        this.payload = payload;
    }

    public Boolean getAutoEvaluate() {
        return autoEvaluate;
    }

    public void setAutoEvaluate(Boolean autoEvaluate) {
        this.autoEvaluate = autoEvaluate;
    }

    public String getEvaluationMethod() {
        return evaluationMethod;
    }

    public void setEvaluationMethod(String evaluationMethod) {
        this.evaluationMethod = evaluationMethod;
    }

    public String getMediaId() {
        return mediaId;
    }

    public void setMediaId(String mediaId) {
        this.mediaId = mediaId;
    }

    public Double getSubmittedX() {
        return submittedX;
    }

    public void setSubmittedX(Double submittedX) {
        this.submittedX = submittedX;
    }

    public Double getSubmittedY() {
        return submittedY;
    }

    public void setSubmittedY(Double submittedY) {
        this.submittedY = submittedY;
    }

    public Double getSubmittedLat() {
        return submittedLat;
    }

    public void setSubmittedLat(Double submittedLat) {
        this.submittedLat = submittedLat;
    }

    public Double getSubmittedLng() {
        return submittedLng;
    }

    public void setSubmittedLng(Double submittedLng) {
        this.submittedLng = submittedLng;
    }
}
