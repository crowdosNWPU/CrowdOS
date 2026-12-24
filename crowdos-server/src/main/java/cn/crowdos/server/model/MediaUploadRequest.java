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

/**
 * Request DTO for uploading a compressed field photo via {@code POST /api/v1/media/upload}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class MediaUploadRequest {

    private String participantId;
    private String taskId;
    private String fileName;
    private String contentType;
    private String dataBase64;
    private Integer width;
    private Integer height;
    private String caption;
    private Long clientTakenAt;
    private Double clientGpsLat;
    private Double clientGpsLng;
    private String clientDevice;
    private String clientExifSource;

    public MediaUploadRequest() {
    }

    public String getParticipantId() {
        return participantId;
    }

    public void setParticipantId(String participantId) {
        this.participantId = participantId;
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public String getDataBase64() {
        return dataBase64;
    }

    public void setDataBase64(String dataBase64) {
        this.dataBase64 = dataBase64;
    }

    public Integer getWidth() {
        return width;
    }

    public void setWidth(Integer width) {
        this.width = width;
    }

    public Integer getHeight() {
        return height;
    }

    public void setHeight(Integer height) {
        this.height = height;
    }

    public String getCaption() {
        return caption;
    }

    public void setCaption(String caption) {
        this.caption = caption;
    }

    public Long getClientTakenAt() {
        return clientTakenAt;
    }

    public void setClientTakenAt(Long clientTakenAt) {
        this.clientTakenAt = clientTakenAt;
    }

    public Double getClientGpsLat() {
        return clientGpsLat;
    }

    public void setClientGpsLat(Double clientGpsLat) {
        this.clientGpsLat = clientGpsLat;
    }

    public Double getClientGpsLng() {
        return clientGpsLng;
    }

    public void setClientGpsLng(Double clientGpsLng) {
        this.clientGpsLng = clientGpsLng;
    }

    public String getClientDevice() {
        return clientDevice;
    }

    public void setClientDevice(String clientDevice) {
        this.clientDevice = clientDevice;
    }

    public String getClientExifSource() {
        return clientExifSource;
    }

    public void setClientExifSource(String clientExifSource) {
        this.clientExifSource = clientExifSource;
    }
}
