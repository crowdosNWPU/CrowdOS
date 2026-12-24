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

import cn.crowdos.server.model.V16Models;

/**
 * Pluggable binary media storage backend contract ({@code LOCAL} disk or {@code S3}/MinIO object storage).
 */
public interface MediaStorageProvider {

    /**
     * Returns the backend type identifier: {@code "LOCAL"} or {@code "S3"}.
     */
    String getStorageType();

    /**
     * Persists media bytes and returns a storage reference (relative disk path or S3 object key).
     *
     * @param mediaId     unique media identifier
     * @param contentType MIME content type (e.g. {@code image/jpeg}, {@code audio/webm})
     * @param bytes       raw binary payload
     * @return stored relative path or S3 object key
     */
    String store(String mediaId, String contentType, byte[] bytes);

    /**
     * Loads previously stored media bytes by storage reference.
     *
     * @param storageRef relative disk path or S3 object key returned by {@link #store}
     * @return raw bytes, or {@code null} if missing
     */
    byte[] load(String storageRef);

    /**
     * Deletes media object by storage reference (idempotent if missing).
     *
     * @param storageRef relative disk path or S3 object key
     */
    void delete(String storageRef);

    /**
     * Returns a sanitized runtime status summary for administrative inspection (never exposes secrets).
     */
    V16Models.MediaStorageStatusView getStatusView();
}
