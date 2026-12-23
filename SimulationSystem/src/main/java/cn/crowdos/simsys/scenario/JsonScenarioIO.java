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
package cn.crowdos.simsys.scenario;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Jackson-backed JSON serializer and deserializer for {@link ScenarioSpec}.
 */
public final class JsonScenarioIO {

    private static final ObjectMapper OBJECT_MAPPER = createObjectMapper();

    private JsonScenarioIO() {
    }

    private static ObjectMapper createObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        return mapper;
    }

    /**
     * Serializes a {@link ScenarioSpec} to formatted JSON.
     *
     * @param spec scenario specification
     * @return JSON string
     */
    public static String toJson(ScenarioSpec spec) {
        if (spec == null) {
            throw new IllegalArgumentException("ScenarioSpec must not be null");
        }
        spec.validate();
        try {
            return OBJECT_MAPPER.writeValueAsString(spec);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize ScenarioSpec to JSON", e);
        }
    }

    /**
     * Deserializes a {@link ScenarioSpec} from JSON and validates its invariants.
     *
     * @param json JSON string
     * @return validated {@link ScenarioSpec}
     */
    public static ScenarioSpec fromJson(String json) {
        if (json == null || json.trim().isEmpty()) {
            throw new IllegalArgumentException("Scenario JSON must not be null or blank");
        }
        try {
            ScenarioSpec spec = OBJECT_MAPPER.readValue(json, ScenarioSpec.class);
            spec.validate();
            return spec;
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to deserialize ScenarioSpec from JSON: " + e.getMessage(), e);
        }
    }

    /**
     * Writes a {@link ScenarioSpec} as UTF-8 JSON to the target file path.
     *
     * @param spec scenario specification
     * @param path output file path
     * @throws IOException if file writing fails
     */
    public static void writeToFile(ScenarioSpec spec, Path path) throws IOException {
        if (path == null) {
            throw new IllegalArgumentException("Output path must not be null");
        }
        Path parent = path.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
        String json = toJson(spec);
        Files.write(path, json.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Reads and validates a {@link ScenarioSpec} from a UTF-8 JSON file.
     *
     * @param path input file path
     * @return validated {@link ScenarioSpec}
     * @throws IOException if file reading fails
     */
    public static ScenarioSpec readFromFile(Path path) throws IOException {
        if (path == null) {
            throw new IllegalArgumentException("Input path must not be null");
        }
        byte[] bytes = Files.readAllBytes(path);
        return fromJson(new String(bytes, StandardCharsets.UTF_8));
    }
}
