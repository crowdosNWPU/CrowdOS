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
package cn.crowdos.server.persistence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared null-safe JDBC binding/reading utilities, JSON serialization helpers, and string/numeric
 * sanitizers used across CrowdOS persistence repositories.
 */
public final class JdbcHelper {

    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private JdbcHelper() {
    }

    public static ObjectMapper getObjectMapper() {
        return JSON_MAPPER;
    }

    public static String serializeStringList(List<String> list) {
        List<String> safe = list == null ? Collections.<String>emptyList() : list;
        try {
            return JSON_MAPPER.writeValueAsString(safe);
        } catch (IOException ex) {
            return "[]";
        }
    }

    public static List<String> deserializeStringList(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new ArrayList<>();
        }
        try {
            List<String> parsed = JSON_MAPPER.readValue(json, new TypeReference<List<String>>() {
            });
            return parsed == null ? new ArrayList<String>() : new ArrayList<>(parsed);
        } catch (IOException ex) {
            return new ArrayList<>();
        }
    }

    public static String serializeObject(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return JSON_MAPPER.writeValueAsString(value);
        } catch (IOException ex) {
            return "{}";
        }
    }

    public static Map<String, Object> deserializeMap(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> parsed = JSON_MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {
            });
            return parsed == null ? new LinkedHashMap<String, Object>() : new LinkedHashMap<>(parsed);
        } catch (IOException ex) {
            return new LinkedHashMap<>();
        }
    }

    public static <T> List<T> deserializeList(String json, TypeReference<List<T>> typeRef) {
        if (json == null || json.trim().isEmpty()) {
            return new ArrayList<>();
        }
        try {
            List<T> parsed = JSON_MAPPER.readValue(json, typeRef);
            return parsed == null ? new ArrayList<T>() : new ArrayList<>(parsed);
        } catch (IOException ex) {
            return new ArrayList<>();
        }
    }

    public static void setNullableString(PreparedStatement ps, int index, String value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, value);
        }
    }

    public static void setNullableClob(
            PreparedStatement ps, int index, String value, boolean postgresDialect) throws SQLException {
        if (value == null) {
            ps.setNull(index, postgresDialect ? Types.VARCHAR : Types.CLOB);
        } else {
            ps.setString(index, value);
        }
    }

    public static void setNullableInt(PreparedStatement ps, int index, Integer value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.INTEGER);
        } else {
            ps.setInt(index, value.intValue());
        }
    }

    public static void setNullableLong(PreparedStatement ps, int index, Long value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.BIGINT);
        } else {
            ps.setLong(index, value.longValue());
        }
    }

    public static void setNullableDouble(PreparedStatement ps, int index, Double value) throws SQLException {
        if (value == null || !Double.isFinite(value.doubleValue())) {
            ps.setNull(index, Types.DOUBLE);
        } else {
            ps.setDouble(index, value.doubleValue());
        }
    }

    public static Integer readNullableInt(ResultSet rs, String column) throws SQLException {
        int val = rs.getInt(column);
        return rs.wasNull() ? null : Integer.valueOf(val);
    }

    public static Long readNullableLong(ResultSet rs, String column) throws SQLException {
        long val = rs.getLong(column);
        return rs.wasNull() ? null : Long.valueOf(val);
    }

    public static Double readNullableDouble(ResultSet rs, String column) throws SQLException {
        double val = rs.getDouble(column);
        return rs.wasNull() ? null : Double.valueOf(val);
    }

    public static double safeFinite(double value, double fallback) {
        return Double.isFinite(value) ? value : fallback;
    }

    public static String trimToMax(String raw, int maxLen) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen);
    }
}
