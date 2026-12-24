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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/**
 * Local filesystem implementation of {@link MediaStorageProvider} persisting field media assets
 * atomically under {@code ${crowdos.storage-dir}/media/} with path-traversal protection.
 */
public class LocalDiskMediaStorageProvider implements MediaStorageProvider {

    public static final String STORAGE_TYPE = "LOCAL";
    public static final String MEDIA_DIR_NAME = "media";

    private static final Logger LOGGER = LoggerFactory.getLogger(LocalDiskMediaStorageProvider.class);

    private final Path storageDir;
    private final Path mediaDir;

    public LocalDiskMediaStorageProvider(Path storageDir) {
        if (storageDir == null) {
            throw new IllegalArgumentException("storageDir must not be null for LocalDiskMediaStorageProvider");
        }
        this.storageDir = storageDir.toAbsolutePath().normalize();
        this.mediaDir = this.storageDir.resolve(MEDIA_DIR_NAME).normalize();
    }

    public Path getStorageDir() {
        return storageDir;
    }

    public Path getMediaDir() {
        return mediaDir;
    }

    @Override
    public String getStorageType() {
        return STORAGE_TYPE;
    }

    @Override
    public String store(String mediaId, String contentType, byte[] bytes) {
        if (mediaId == null || mediaId.trim().isEmpty()) {
            throw new IllegalArgumentException("mediaId must not be null or blank");
        }
        if (bytes == null) {
            throw new IllegalArgumentException("Media payload bytes must not be null");
        }
        String safeStem = sanitizeMediaFileStem(mediaId.trim());
        String ext = extensionForMime(contentType);
        String fileName = safeStem + ext;
        Path target = mediaDir.resolve(fileName).normalize();
        if (!target.startsWith(mediaDir)) {
            throw new IllegalArgumentException("Unsafe media file path rejected for id: " + mediaId);
        }

        Path tempFile = null;
        try {
            if (!Files.exists(mediaDir)) {
                Files.createDirectories(mediaDir);
            }
            tempFile = Files.createTempFile(mediaDir, safeStem + ".", ".tmp");
            Files.write(tempFile, bytes);
            try {
                Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFallback) {
                Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
            }
            tempFile = null;
            return MEDIA_DIR_NAME + "/" + fileName;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to write local media file " + target + ": " + ex.getMessage(), ex);
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Best-effort temp cleanup
                }
            }
        }
    }

    @Override
    public byte[] load(String storageRef) {
        Path resolved = resolveSafePath(storageRef, false);
        if (resolved == null || !Files.isRegularFile(resolved)) {
            return null;
        }
        try {
            return Files.readAllBytes(resolved);
        } catch (IOException ex) {
            LOGGER.warn("Failed to read local media file {}: {}", resolved, ex.getMessage());
            return null;
        }
    }

    @Override
    public void delete(String storageRef) {
        Path resolved = resolveSafePath(storageRef, true);
        if (resolved == null) {
            return;
        }
        try {
            Files.deleteIfExists(resolved);
        } catch (IOException ex) {
            LOGGER.warn("Failed to delete local media file {}: {}", resolved, ex.getMessage());
        }
    }

    @Override
    public V16Models.MediaStorageStatusView getStatusView() {
        boolean healthy;
        try {
            if (Files.exists(mediaDir)) {
                healthy = Files.isDirectory(mediaDir) && Files.isWritable(mediaDir);
            } else if (Files.exists(storageDir)) {
                healthy = Files.isDirectory(storageDir) && Files.isWritable(storageDir);
            } else {
                Path parent = storageDir.getParent();
                healthy = parent != null && Files.exists(parent) && Files.isWritable(parent);
            }
        } catch (RuntimeException ex) {
            healthy = false;
        }
        return new V16Models.MediaStorageStatusView(
                STORAGE_TYPE,
                null,
                null,
                null,
                mediaDir.toString(),
                healthy
        );
    }

    private Path resolveSafePath(String storageRef, boolean requireMediaSubdir) {
        if (storageRef == null || storageRef.trim().isEmpty()) {
            return null;
        }
        String normalized = storageRef.trim().replace('\\', '/');
        if (normalized.startsWith("/") || normalized.contains("..")) {
            LOGGER.warn("Rejected suspicious local media reference: {}", storageRef);
            return null;
        }
        Path candidate = storageDir.resolve(normalized).normalize();
        if (!candidate.startsWith(storageDir)) {
            LOGGER.warn("Rejected path-traversal local media reference: {}", storageRef);
            return null;
        }
        if (requireMediaSubdir && !candidate.startsWith(mediaDir)) {
            LOGGER.warn("Rejected media deletion outside media directory: {}", storageRef);
            return null;
        }
        if (!Files.isRegularFile(candidate) && !normalized.startsWith(MEDIA_DIR_NAME + "/")) {
            Path inMedia = mediaDir.resolve(normalized).normalize();
            if (inMedia.startsWith(mediaDir) && Files.isRegularFile(inMedia)) {
                return inMedia;
            }
        }
        return candidate;
    }

    static String sanitizeMediaFileStem(String mediaId) {
        StringBuilder sb = new StringBuilder(mediaId.length());
        for (int i = 0; i < mediaId.length(); i++) {
            char c = mediaId.charAt(i);
            if ((c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '-'
                    || c == '_') {
                sb.append(c);
            }
        }
        if (sb.length() == 0) {
            throw new IllegalArgumentException("Invalid mediaId: " + mediaId);
        }
        return sb.toString();
    }

    static String extensionForMime(String contentType) {
        if (contentType == null) {
            return ".bin";
        }
        String lower = contentType.trim().toLowerCase(Locale.ROOT);
        if ("image/jpeg".equals(lower) || "image/jpg".equals(lower)) {
            return ".jpg";
        }
        if ("image/png".equals(lower)) {
            return ".png";
        }
        if ("image/webp".equals(lower)) {
            return ".webp";
        }
        if ("audio/webm".equals(lower)) {
            return ".webm";
        }
        if ("audio/mpeg".equals(lower) || "audio/mp3".equals(lower)) {
            return ".mp3";
        }
        if ("audio/wav".equals(lower) || "audio/x-wav".equals(lower)) {
            return ".wav";
        }
        if ("audio/ogg".equals(lower)) {
            return ".ogg";
        }
        return ".bin";
    }
}
