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
package cn.crowdos.starter;

import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;

import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrowdOSPropertiesTest {

    @Test
    void defaultValuesAreValidAndMatchSpecification() {
        CrowdOSProperties properties = new CrowdOSProperties();

        assertEquals("DefaultAlgo", properties.getDefaultAlgorithm());
        assertTrue(properties.isAutoInitializeKernel());
        assertEquals(CrowdOSProperties.StorageType.MEMORY, properties.getStorageType());
        assertEquals("crowdos-data", properties.getStorageDir());
        assertEquals(0.7, properties.getGoodQualityThreshold(), 1e-9);
        assertEquals(0.4, properties.getBadQualityThreshold(), 1e-9);
        assertFalse(properties.isEnableEventLogging());

        assertTrue(properties.hasDefaultAlgorithm());
        assertEquals("DefaultAlgo", properties.getTrimmedDefaultAlgorithm());
        assertFalse(properties.isJsonStorage());
        assertFalse(properties.isH2Storage());
        assertFalse(properties.isPersistentStorage());
        assertEquals(Paths.get("crowdos-data"), properties.resolveStoragePath());
        assertDoesNotThrow(properties::validate);
    }

    @Test
    void helperMethodsHandleBlankAlgorithmAndJsonStorage() {
        CrowdOSProperties properties = new CrowdOSProperties();
        properties.setDefaultAlgorithm("  STCorrelatedMTA  ");
        properties.setStorageType(CrowdOSProperties.StorageType.JSON);
        properties.setStorageDir("  /tmp/crowdos-store  ");
        properties.setGoodQualityThreshold(1.0);
        properties.setBadQualityThreshold(0.0);

        assertTrue(properties.hasDefaultAlgorithm());
        assertEquals("STCorrelatedMTA", properties.getTrimmedDefaultAlgorithm());
        assertTrue(properties.isJsonStorage());
        assertFalse(properties.isH2Storage());
        assertTrue(properties.isPersistentStorage());
        assertEquals(Paths.get("/tmp/crowdos-store"), properties.resolveStoragePath());
        assertDoesNotThrow(properties::validate);

        properties.setDefaultAlgorithm("   ");
        assertFalse(properties.hasDefaultAlgorithm());
        assertEquals("", properties.getTrimmedDefaultAlgorithm());

        properties.setDefaultAlgorithm(null);
        assertFalse(properties.hasDefaultAlgorithm());
        assertEquals("", properties.getTrimmedDefaultAlgorithm());
    }

    @Test
    void h2StorageTypeSupportsHelpersAndRequiresNonBlankStorageDir() {
        CrowdOSProperties properties = new CrowdOSProperties();
        properties.setStorageType(CrowdOSProperties.StorageType.H2);
        properties.setStorageDir("  ./crowdos-h2-data  ");

        assertEquals(CrowdOSProperties.StorageType.H2, properties.getStorageType());
        assertFalse(properties.isJsonStorage());
        assertTrue(properties.isH2Storage());
        assertTrue(properties.isPersistentStorage());
        assertEquals(Paths.get("./crowdos-h2-data"), properties.resolveStoragePath());
        assertDoesNotThrow(properties::validate);

        CrowdOSProperties blankH2Dir = new CrowdOSProperties();
        blankH2Dir.setStorageType(CrowdOSProperties.StorageType.H2);
        blankH2Dir.setStorageDir("   ");
        assertThrows(IllegalArgumentException.class, blankH2Dir::validate);
        assertThrows(IllegalArgumentException.class, blankH2Dir::resolveStoragePath);

        CrowdOSProperties nullH2Dir = new CrowdOSProperties();
        nullH2Dir.setStorageType(CrowdOSProperties.StorageType.H2);
        nullH2Dir.setStorageDir(null);
        assertThrows(IllegalArgumentException.class, nullH2Dir::validate);
    }

    @Test
    void postgresStorageTypeSupportsHelpersAndRequiresNonBlankStorageDir() {
        CrowdOSProperties properties = new CrowdOSProperties();
        properties.setStorageType(CrowdOSProperties.StorageType.POSTGRES);
        properties.setStorageDir("  ./crowdos-pg-media  ");

        assertEquals(CrowdOSProperties.StorageType.POSTGRES, properties.getStorageType());
        assertFalse(properties.isJsonStorage());
        assertFalse(properties.isH2Storage());
        assertTrue(properties.isPostgresStorage());
        assertTrue(properties.isDatabaseStorage());
        assertTrue(properties.isPersistentStorage());
        assertEquals(Paths.get("./crowdos-pg-media"), properties.resolveStoragePath());
        assertDoesNotThrow(properties::validate);

        CrowdOSProperties blankPgDir = new CrowdOSProperties();
        blankPgDir.setStorageType(CrowdOSProperties.StorageType.POSTGRES);
        blankPgDir.setStorageDir("   ");
        assertThrows(IllegalArgumentException.class, blankPgDir::validate);
    }

    @Test
    void validateRejectsInvalidStorageAndThresholdCombinations() {
        CrowdOSProperties nullStorage = new CrowdOSProperties();
        nullStorage.setStorageType(null);
        assertThrows(IllegalArgumentException.class, nullStorage::validate);

        CrowdOSProperties blankJsonDir = new CrowdOSProperties();
        blankJsonDir.setStorageType(CrowdOSProperties.StorageType.JSON);
        blankJsonDir.setStorageDir("   ");
        assertThrows(IllegalArgumentException.class, blankJsonDir::validate);
        assertThrows(IllegalArgumentException.class, blankJsonDir::resolveStoragePath);

        CrowdOSProperties invertedThresholds = new CrowdOSProperties();
        invertedThresholds.setBadQualityThreshold(0.8);
        invertedThresholds.setGoodQualityThreshold(0.5);
        assertThrows(IllegalArgumentException.class, invertedThresholds::validate);

        CrowdOSProperties negativeBadThreshold = new CrowdOSProperties();
        negativeBadThreshold.setBadQualityThreshold(-0.1);
        assertThrows(IllegalArgumentException.class, negativeBadThreshold::validate);

        CrowdOSProperties aboveOneGoodThreshold = new CrowdOSProperties();
        aboveOneGoodThreshold.setGoodQualityThreshold(1.1);
        assertThrows(IllegalArgumentException.class, aboveOneGoodThreshold::validate);

        CrowdOSProperties nanThreshold = new CrowdOSProperties();
        nanThreshold.setGoodQualityThreshold(Double.NaN);
        assertThrows(IllegalArgumentException.class, nanThreshold::validate);
    }

    @Test
    void autoConfigurationImportsRegistersCrowdOSAutoConfiguration() throws Exception {
        ClassLoader cl = CrowdOSAutoConfiguration.class.getClassLoader();
        assertTrue(
                CrowdOSAutoConfiguration.class.isAnnotationPresent(AutoConfiguration.class),
                "CrowdOSAutoConfiguration must be annotated with @AutoConfiguration"
        );

        ImportCandidates candidates = ImportCandidates.load(AutoConfiguration.class, cl);
        List<String> autoConfigs = new ArrayList<>();
        candidates.forEach(autoConfigs::add);
        assertTrue(
                autoConfigs.contains(CrowdOSAutoConfiguration.class.getName()),
                "META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports "
                        + "must register CrowdOSAutoConfiguration"
        );

        Enumeration<URL> legacyFactories = cl.getResources("META-INF/spring.factories");
        while (legacyFactories.hasMoreElements()) {
            URL url = legacyFactories.nextElement();
            try (InputStream is = url.openStream()) {
                String content = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                assertFalse(
                        content.contains(CrowdOSAutoConfiguration.class.getName()),
                        "Obsolete META-INF/spring.factories entry must be removed: " + url
                );
            }
        }

        Kernel.shutdown();
        try (AnnotationConfigApplicationContext ctx =
                     new AnnotationConfigApplicationContext(EnableAutoConfigProbe.class)) {
            assertNotNull(ctx.getBean(CrowdOSAutoConfiguration.class));
            assertTrue(ctx.getBean(CrowdKernel.class).isInitialed());
        } finally {
            Kernel.shutdown();
        }
    }

    @Configuration
    @EnableAutoConfiguration
    static class EnableAutoConfigProbe {
    }

    @Test
    void springConfigurationMetadataDocumentsAllCrowdOSProperties() throws Exception {
        ClassLoader cl = CrowdOSProperties.class.getClassLoader();
        try (InputStream is = cl.getResourceAsStream("META-INF/spring-configuration-metadata.json")) {
            assertNotNull(is, "META-INF/spring-configuration-metadata.json must exist on classpath");
            ObjectMapper mapper = new ObjectMapper();
            JsonNode root = mapper.readTree(is);

            assertTrue(root.has("groups"));
            assertTrue(root.has("properties"));
            assertTrue(root.has("hints"));

            Set<String> propertyNames = new HashSet<>();
            for (JsonNode prop : root.get("properties")) {
                propertyNames.add(prop.get("name").asText());
            }

            assertTrue(propertyNames.contains("crowdos.default-algorithm"));
            assertTrue(propertyNames.contains("crowdos.auto-initialize-kernel"));
            assertTrue(propertyNames.contains("crowdos.storage-type"));
            assertTrue(propertyNames.contains("crowdos.storage-dir"));
            assertTrue(propertyNames.contains("crowdos.good-quality-threshold"));
            assertTrue(propertyNames.contains("crowdos.bad-quality-threshold"));
            assertTrue(propertyNames.contains("crowdos.enable-event-logging"));
            assertEquals(7, propertyNames.size());

            Set<String> storageHints = new HashSet<>();
            for (JsonNode hint : root.get("hints")) {
                if ("crowdos.storage-type".equals(hint.get("name").asText())) {
                    for (JsonNode value : hint.get("values")) {
                        storageHints.add(value.get("value").asText());
                    }
                }
            }
            assertTrue(storageHints.contains("MEMORY"));
            assertTrue(storageHints.contains("JSON"));
            assertTrue(storageHints.contains("H2"));
            assertTrue(storageHints.contains("POSTGRES"));
        }
    }
}
