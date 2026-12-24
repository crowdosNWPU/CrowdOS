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
package cn.crowdos.starter.sdk;

import cn.crowdos.aaas.algorithms.STCorrelatedMTAFactory;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.algorithms.AlgoFactory;
import cn.crowdos.kernel.algorithms.AlgoFactoryAdapter;
import cn.crowdos.kernel.algorithms.AlgoFactoryProvider;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.kernel.algorithms.PaperReference;
import cn.crowdos.kernel.system.SystemResourceCollection;
import cn.crowdos.starter.CrowdOSAutoConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrowdOSPluginSupportTest {

    private AnnotationConfigApplicationContext context;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
    }

    @AfterEach
    void tearDown() {
        if (context != null) {
            context.close();
            context = null;
        }
        Kernel.shutdown();
    }

    @Test
    void validatePaperReferenceSucceedsForValidAnnotatedClasses() {
        assertTrue(CrowdOSPluginSupport.hasPaperReference(STCorrelatedMTAFactory.class));
        assertTrue(CrowdOSPluginSupport.hasPaperReference(AnnotatedCustomFactory.class));
        assertTrue(CrowdOSPluginSupport.hasPaperReference(AnnotatedProvider.class));

        CrowdOSPluginSupport.ValidationResult result =
                CrowdOSPluginSupport.validatePaperReference(AnnotatedCustomFactory.class);
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
        assertTrue(result.getWarnings().isEmpty());
        assertTrue(result.hasPaperReference());
        assertEquals("IEEE TMC", result.getMetadata().getVenue());
        assertEquals(2025, result.getMetadata().getYear());

        PaperReference required = CrowdOSPluginSupport.requirePaperReference(AnnotatedCustomFactory.class);
        assertEquals("Adaptive CrowdOS Demo Assignment", required.title());

        // Missing optional category/summary produces warnings but remains valid
        CrowdOSPluginSupport.ValidationResult minimalResult =
                CrowdOSPluginSupport.validatePaperReference(MinimalAnnotatedFactory.class);
        assertTrue(minimalResult.isValid());
        assertFalse(minimalResult.getWarnings().isEmpty());
    }

    @Test
    void validatePaperReferenceRejectsMissingNullAndMalformedAnnotations() {
        assertFalse(CrowdOSPluginSupport.hasPaperReference(null));
        assertFalse(CrowdOSPluginSupport.hasPaperReference(AlgoFactoryAdapter.class));

        CrowdOSPluginSupport.ValidationResult missing =
                CrowdOSPluginSupport.validatePaperReference(AlgoFactoryAdapter.class);
        assertFalse(missing.isValid());
        assertFalse(missing.hasPaperReference());
        assertFalse(missing.getErrors().isEmpty());
        assertThrows(
                IllegalArgumentException.class,
                () -> CrowdOSPluginSupport.requirePaperReference(AlgoFactoryAdapter.class)
        );

        CrowdOSPluginSupport.ValidationResult malformed =
                CrowdOSPluginSupport.validatePaperReference(InvalidPaperRefFactory.class);
        assertFalse(malformed.isValid());
        assertTrue(malformed.getErrors().size() >= 3);
        assertThrows(
                IllegalArgumentException.class,
                () -> CrowdOSPluginSupport.requirePaperReference(InvalidPaperRefFactory.class)
        );

        assertFalse(CrowdOSPluginSupport.validatePaperReference((Class<?>) null).isValid());
        assertFalse(CrowdOSPluginSupport.validatePaperReference((AlgoFactory) null).isValid());
        assertFalse(CrowdOSPluginSupport.validatePaperReference((AlgoFactoryProvider) null).isValid());
    }

    @Test
    void validatePluginChecksNameFactoryCreationAndPaperReference() {
        CrowdOSPluginSupport.ValidationResult valid =
                CrowdOSPluginSupport.validatePlugin(new AnnotatedFactoryProvider(), null, true);
        assertTrue(valid.isValid());
        assertTrue(valid.hasPaperReference());
        assertEquals("AnnotatedPlugin", valid.getMetadata().getName());

        CrowdOSPluginSupport.ValidationResult unannotatedStrict =
                CrowdOSPluginSupport.validatePlugin(new PlainProvider(), null, true);
        assertFalse(unannotatedStrict.isValid());
        assertFalse(unannotatedStrict.getErrors().isEmpty());

        CrowdOSPluginSupport.ValidationResult unannotatedLenient =
                CrowdOSPluginSupport.validatePlugin(new PlainProvider(), null, false);
        assertTrue(unannotatedLenient.isValid());
        assertFalse(unannotatedLenient.hasPaperReference());
        assertFalse(unannotatedLenient.getWarnings().isEmpty());

        CrowdOSPluginSupport.ValidationResult brokenProvider =
                CrowdOSPluginSupport.validatePlugin(new BrokenProvider(), null, false);
        assertFalse(brokenProvider.isValid());
        assertTrue(brokenProvider.getErrors().size() >= 2);
    }

    @Test
    void registerAlgorithmAndProviderIntoSpringManagedKernel() {
        context = new AnnotationConfigApplicationContext(StarterConfig.class);
        CrowdKernel kernel = context.getBean(CrowdKernel.class);

        AlgoFactory annotatedFactory = new AnnotatedCustomFactory(kernel.getSystemResourceCollection());
        AlgorithmMetadata metadata = CrowdOSPluginSupport.registerAlgorithm(
                kernel, "CustomStarterAlgo", annotatedFactory, true, true
        );

        assertNotNull(metadata);
        assertTrue(metadata.hasPaperReference());
        assertEquals("CustomStarterAlgo", metadata.getName());
        assertEquals("IEEE TMC", metadata.getVenue());
        assertTrue(kernel.getRegisteredAlgorithms().contains("CustomStarterAlgo"));
        assertEquals("CustomStarterAlgo", kernel.getActiveAlgorithm());

        // Strict registration rejects unannotated factories without mutating the kernel
        AlgoFactory plainFactory = new AlgoFactoryAdapter(kernel.getSystemResourceCollection());
        assertThrows(
                IllegalArgumentException.class,
                () -> CrowdOSPluginSupport.registerAlgorithm(kernel, "UnannotatedStrict", plainFactory, false, true)
        );
        assertFalse(kernel.getRegisteredAlgorithms().contains("UnannotatedStrict"));

        // Non-strict registration succeeds
        AlgorithmMetadata plainMeta = CrowdOSPluginSupport.registerAlgorithm(
                kernel, "UnannotatedAllowed", plainFactory, false, false
        );
        assertFalse(plainMeta.hasPaperReference());
        assertTrue(kernel.getRegisteredAlgorithms().contains("UnannotatedAllowed"));

        // Register via AlgoFactoryProvider
        AlgorithmMetadata providerMeta = CrowdOSPluginSupport.registerProvider(
                kernel, new AnnotatedProvider(), true, true
        );
        assertTrue(providerMeta.hasPaperReference());
        assertEquals("AnnotatedProviderAlgo", kernel.getActiveAlgorithm());
        assertTrue(kernel.getRegisteredAlgorithms().contains("AnnotatedProviderAlgo"));
    }

    @Test
    void registerAlgorithmRejectsUninitializedKernel() {
        CrowdKernel uninitialized = Kernel.getKernel();
        AlgoFactory factory = new AnnotatedCustomFactory(new SystemResourceCollection());

        assertThrows(
                IllegalStateException.class,
                () -> CrowdOSPluginSupport.registerAlgorithm(uninitialized, "LateAlgo", factory)
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> CrowdOSPluginSupport.registerAlgorithm(null, "LateAlgo", factory)
        );
    }

    @Test
    void discoverSpiPluginsFindsAllPaperAlgorithmsFromClasspathAndKernel() {
        List<CrowdOSPluginSupport.DiscoveredPlugin> discovered = CrowdOSPluginSupport.discoverSpiPlugins();
        List<String> names = CrowdOSPluginSupport.listDiscoveredSpiNames();

        assertEquals(discovered.size(), names.size());
        assertTrue(discovered.size() >= 10);

        Set<String> expectedPaperPlugins = new HashSet<>(Arrays.asList(
                "STCorrelatedMTA",
                "CompactDAG",
                "OnlineMultiSkill",
                "RobustTA",
                "TaskMe",
                "PrivacyTruthfulAuction",
                "CCS_TA",
                "iCrowd"
        ));
        Set<String> expectedExtensionPlugins = new HashSet<>(Arrays.asList(
                "HeteroCollab",
                "StackelbergIncentive"
        ));

        for (String paperName : expectedPaperPlugins) {
            assertTrue(names.contains(paperName), "Missing paper SPI plugin: " + paperName);
        }
        for (String extName : expectedExtensionPlugins) {
            assertTrue(names.contains(extName), "Missing non-paper SPI extension plugin: " + extName);
        }

        Map<String, CrowdOSPluginSupport.DiscoveredPlugin> byName = new HashMap<>();
        for (CrowdOSPluginSupport.DiscoveredPlugin plugin : discovered) {
            byName.put(plugin.getName(), plugin);
        }

        CrowdOSPluginSupport.DiscoveredPlugin stMta = byName.get("STCorrelatedMTA");
        assertNotNull(stMta);
        assertTrue(stMta.hasPaperReference());
        assertEquals("IEEE TMC", stMta.getMetadata().getVenue());
        assertEquals(2019, stMta.getMetadata().getYear());

        CrowdOSPluginSupport.DiscoveredPlugin ccsTa = byName.get("CCS_TA");
        assertNotNull(ccsTa);
        assertTrue(ccsTa.hasPaperReference());
        assertEquals("ACM UbiComp", ccsTa.getMetadata().getVenue());
        assertEquals(2015, ccsTa.getMetadata().getYear());

        CrowdOSPluginSupport.DiscoveredPlugin iCrowd = byName.get("iCrowd");
        assertNotNull(iCrowd);
        assertTrue(iCrowd.hasPaperReference());
        assertEquals("IEEE TMC", iCrowd.getMetadata().getVenue());
        assertEquals(2016, iCrowd.getMetadata().getYear());

        context = new AnnotationConfigApplicationContext(StarterConfig.class);
        CrowdKernel kernel = context.getBean(CrowdKernel.class);
        List<CrowdOSPluginSupport.DiscoveredPlugin> fromKernel = CrowdOSPluginSupport.discoverSpiPlugins(kernel);
        assertEquals(discovered.size(), fromKernel.size());

        int paperPluginCount = 0;
        for (CrowdOSPluginSupport.DiscoveredPlugin plugin : fromKernel) {
            assertTrue(kernel.getRegisteredAlgorithms().contains(plugin.getName()));
            if (expectedPaperPlugins.contains(plugin.getName())) {
                assertTrue(plugin.hasPaperReference(),
                        "Verified paper plugin must carry @PaperReference: " + plugin.getName());
                paperPluginCount++;
            } else if (expectedExtensionPlugins.contains(plugin.getName())) {
                assertFalse(plugin.hasPaperReference(),
                        "Non-paper SPI extension must NOT carry fabricated @PaperReference: " + plugin.getName());
            }
        }
        assertEquals(8, paperPluginCount);
    }

    @Configuration
    @ImportAutoConfiguration(CrowdOSAutoConfiguration.class)
    static class StarterConfig {
    }

    @PaperReference(
            title = "Adaptive CrowdOS Demo Assignment",
            authors = "CrowdOS Team",
            venue = "IEEE TMC",
            year = 2025,
            category = "Multi-Task Assignment",
            summary = "Test paper-annotated factory for Starter SDK verification."
    )
    static final class AnnotatedCustomFactory extends AlgoFactoryAdapter {
        AnnotatedCustomFactory(SystemResourceCollection resourceCollection) {
            super(resourceCollection);
        }
    }

    @PaperReference(
            title = "Minimal Paper Reference",
            authors = "CrowdOS Team",
            venue = "ACM UbiComp",
            year = 2024
    )
    static final class MinimalAnnotatedFactory extends AlgoFactoryAdapter {
        MinimalAnnotatedFactory(SystemResourceCollection resourceCollection) {
            super(resourceCollection);
        }
    }

    @PaperReference(
            title = "   ",
            authors = "",
            venue = " ",
            year = 1800
    )
    static final class InvalidPaperRefFactory extends AlgoFactoryAdapter {
        InvalidPaperRefFactory(SystemResourceCollection resourceCollection) {
            super(resourceCollection);
        }
    }

    static final class AnnotatedFactoryProvider implements AlgoFactoryProvider {
        @Override
        public String getName() {
            return "AnnotatedPlugin";
        }

        @Override
        public AlgoFactory create(SystemResourceCollection resourceCollection) {
            return new AnnotatedCustomFactory(resourceCollection);
        }
    }

    @PaperReference(
            title = "Provider Annotated Scheduling",
            authors = "CrowdOS Team",
            venue = "AAMAS",
            year = 2026,
            category = "Plugin SDK",
            summary = "Demonstrates @PaperReference placed on AlgoFactoryProvider."
    )
    static final class AnnotatedProvider implements AlgoFactoryProvider {
        @Override
        public String getName() {
            return "AnnotatedProviderAlgo";
        }

        @Override
        public AlgoFactory create(SystemResourceCollection resourceCollection) {
            return new AlgoFactoryAdapter(resourceCollection);
        }
    }

    static final class PlainProvider implements AlgoFactoryProvider {
        @Override
        public String getName() {
            return "PlainPlugin";
        }

        @Override
        public AlgoFactory create(SystemResourceCollection resourceCollection) {
            return new AlgoFactoryAdapter(resourceCollection);
        }
    }

    static final class BrokenProvider implements AlgoFactoryProvider {
        @Override
        public String getName() {
            return "   ";
        }

        @Override
        public AlgoFactory create(SystemResourceCollection resourceCollection) {
            return null;
        }
    }
}
