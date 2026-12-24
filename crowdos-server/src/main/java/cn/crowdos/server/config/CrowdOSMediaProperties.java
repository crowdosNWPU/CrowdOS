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
package cn.crowdos.server.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Locale;

/**
 * Externalized configuration for v1.6.0 pluggable media asset storage ({@code crowdos.media.*}).
 *
 * <p>Defaults to {@code LOCAL} filesystem storage under {@code ${crowdos.storage-dir}/media}.
 * When {@code storageType=S3}, uploaded field photos and audio assets are stored in any
 * S3-compatible object store (AWS S3, MinIO, Cloudflare R2, Aliyun OSS) using pure JDK SigV4.</p>
 */
@ConfigurationProperties(prefix = "crowdos.media")
public class CrowdOSMediaProperties {

    private String storageType = "LOCAL";
    private String s3Endpoint = "";
    private String s3Bucket = "";
    private String s3Region = "us-east-1";
    private String s3AccessKey = "";
    private String s3SecretKey = "";
    private boolean s3PathStyleAccess = true;
    private String s3KeyPrefix = "crowdos-media";

    public String getStorageType() {
        return storageType;
    }

    public void setStorageType(String storageType) {
        if (storageType == null || storageType.trim().isEmpty()) {
            this.storageType = "LOCAL";
        } else {
            this.storageType = storageType.trim().toUpperCase(Locale.ROOT);
        }
    }

    public boolean isS3Storage() {
        return "S3".equalsIgnoreCase(storageType);
    }

    public String getS3Endpoint() {
        return s3Endpoint;
    }

    public void setS3Endpoint(String s3Endpoint) {
        this.s3Endpoint = s3Endpoint == null ? "" : s3Endpoint.trim();
    }

    public String getS3Bucket() {
        return s3Bucket;
    }

    public void setS3Bucket(String s3Bucket) {
        this.s3Bucket = s3Bucket == null ? "" : s3Bucket.trim();
    }

    public String getS3Region() {
        return s3Region;
    }

    public void setS3Region(String s3Region) {
        this.s3Region = (s3Region == null || s3Region.trim().isEmpty()) ? "us-east-1" : s3Region.trim();
    }

    public String getS3AccessKey() {
        return s3AccessKey;
    }

    public void setS3AccessKey(String s3AccessKey) {
        this.s3AccessKey = s3AccessKey == null ? "" : s3AccessKey.trim();
    }

    public String getS3SecretKey() {
        return s3SecretKey;
    }

    public void setS3SecretKey(String s3SecretKey) {
        this.s3SecretKey = s3SecretKey == null ? "" : s3SecretKey.trim();
    }

    public boolean isS3PathStyleAccess() {
        return s3PathStyleAccess;
    }

    public void setS3PathStyleAccess(boolean s3PathStyleAccess) {
        this.s3PathStyleAccess = s3PathStyleAccess;
    }

    public String getS3KeyPrefix() {
        return s3KeyPrefix;
    }

    public void setS3KeyPrefix(String s3KeyPrefix) {
        this.s3KeyPrefix = (s3KeyPrefix == null || s3KeyPrefix.trim().isEmpty())
                ? "crowdos-media"
                : s3KeyPrefix.trim();
    }
}
