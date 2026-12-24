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
 * Metadata view of an uploaded multimodal media attachment (e.g., compressed field photo).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class MediaItemView {

    private String id;
    private String campaignId;
    private String taskId;
    private String participantId;
    private String fileName;
    private String contentType;
    private long sizeBytes;
    private Integer width;
    private Integer height;
    private String caption;
    private long createdAt;
    private String url;
    private String sha256;
    private Long exifTakenAt;
    private Double exifLat;
    private Double exifLng;
    private String exifDevice;
    private String exifSource;
    private String duplicateOfMediaId;
    private String duplicateOfTaskId;

    public MediaItemView() {
    }

    public MediaItemView(MediaItemView other) {
        if (other != null) {
            this.id = other.id;
            this.campaignId = other.campaignId;
            this.taskId = other.taskId;
            this.participantId = other.participantId;
            this.fileName = other.fileName;
            this.contentType = other.contentType;
            this.sizeBytes = other.sizeBytes;
            this.width = other.width;
            this.height = other.height;
            this.caption = other.caption;
            this.createdAt = other.createdAt;
            this.url = other.url;
            this.sha256 = other.sha256;
            this.exifTakenAt = other.exifTakenAt;
            this.exifLat = other.exifLat;
            this.exifLng = other.exifLng;
            this.exifDevice = other.exifDevice;
            this.exifSource = other.exifSource;
            this.duplicateOfMediaId = other.duplicateOfMediaId;
            this.duplicateOfTaskId = other.duplicateOfTaskId;
        }
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getCampaignId() {
        return campaignId;
    }

    public void setCampaignId(String campaignId) {
        this.campaignId = campaignId;
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getParticipantId() {
        return participantId;
    }

    public void setParticipantId(String participantId) {
        this.participantId = participantId;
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

    public long getSizeBytes() {
        return sizeBytes;
    }

    public void setSizeBytes(long sizeBytes) {
        this.sizeBytes = sizeBytes;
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

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getSha256() {
        return sha256;
    }

    public void setSha256(String sha256) {
        this.sha256 = sha256;
    }

    public Long getExifTakenAt() {
        return exifTakenAt;
    }

    public void setExifTakenAt(Long exifTakenAt) {
        this.exifTakenAt = exifTakenAt;
    }

    public Double getExifLat() {
        return exifLat;
    }

    public void setExifLat(Double exifLat) {
        this.exifLat = exifLat;
    }

    public Double getExifLng() {
        return exifLng;
    }

    public void setExifLng(Double exifLng) {
        this.exifLng = exifLng;
    }

    public String getExifDevice() {
        return exifDevice;
    }

    public void setExifDevice(String exifDevice) {
        this.exifDevice = exifDevice;
    }

    public String getExifSource() {
        return exifSource;
    }

    public void setExifSource(String exifSource) {
        this.exifSource = exifSource;
    }

    public String getDuplicateOfMediaId() {
        return duplicateOfMediaId;
    }

    public void setDuplicateOfMediaId(String duplicateOfMediaId) {
        this.duplicateOfMediaId = duplicateOfMediaId;
    }

    public String getDuplicateOfTaskId() {
        return duplicateOfTaskId;
    }

    public void setDuplicateOfTaskId(String duplicateOfTaskId) {
        this.duplicateOfTaskId = duplicateOfTaskId;
    }
}
