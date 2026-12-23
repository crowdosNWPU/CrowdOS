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

import cn.crowdos.server.model.MediaItemView;

import java.util.Arrays;

/**
 * Immutable container pairing stored media metadata with its raw binary image bytes.
 */
public class StoredMediaPayload {

    private final MediaItemView metadata;
    private final byte[] bytes;

    public StoredMediaPayload(MediaItemView metadata, byte[] bytes) {
        this.metadata = metadata;
        this.bytes = bytes == null ? new byte[0] : Arrays.copyOf(bytes, bytes.length);
    }

    public MediaItemView getMetadata() {
        return metadata;
    }

    public byte[] getBytes() {
        return Arrays.copyOf(bytes, bytes.length);
    }
}
