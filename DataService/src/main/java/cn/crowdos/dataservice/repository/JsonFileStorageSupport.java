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
package cn.crowdos.dataservice.repository;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Shared Jackson and atomic file I/O helpers for JSON file-backed repositories.
 */
final class JsonFileStorageSupport {

    private JsonFileStorageSupport() {
    }

    static ObjectMapper createDefaultObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        return mapper;
    }

    static Path resolveStorageFile(Path storageDirectory, String defaultFileName) {
        if (storageDirectory == null) {
            throw new IllegalArgumentException("storageDirectory must not be null");
        }
        try {
            Files.createDirectories(storageDirectory);
        } catch (IOException e) {
            throw new RepositoryStorageException(
                    "Failed to create repository directory: " + storageDirectory, e
            );
        }
        return storageDirectory.resolve(defaultFileName);
    }

    static <T> T readIfExists(ObjectMapper mapper, Path file, TypeReference<T> typeReference) {
        if (!Files.exists(file)) {
            return null;
        }
        try {
            if (Files.size(file) == 0L) {
                return null;
            }
            return mapper.readValue(file.toFile(), typeReference);
        } catch (IOException e) {
            throw new RepositoryStorageException("Failed to read repository file: " + file, e);
        }
    }

    static void writeAtomically(ObjectMapper mapper, Path file, Object payload) {
        Path parent = file.getParent();
        Path tempFile = null;
        try {
            if (parent != null) {
                Files.createDirectories(parent);
            }
            tempFile = Files.createTempFile(parent, file.getFileName().toString() + ".", ".tmp");
            mapper.writeValue(tempFile.toFile(), payload);
            try {
                Files.move(tempFile, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tempFile, file, StandardCopyOption.REPLACE_EXISTING);
            }
            tempFile = null;
        } catch (IOException e) {
            throw new RepositoryStorageException("Failed to write repository file: " + file, e);
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Best-effort cleanup of orphaned temp file
                }
            }
        }
    }
}
