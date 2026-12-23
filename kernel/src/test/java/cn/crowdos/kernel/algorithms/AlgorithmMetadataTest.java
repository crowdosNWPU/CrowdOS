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
package cn.crowdos.kernel.algorithms;

import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.UninitializedKernelException;
import cn.crowdos.kernel.system.SystemResourceCollection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AlgorithmMetadataTest {

    @PaperReference(
            title = "Heterogeneous Multi-Task Assignment in Mobile Crowdsensing",
            authors = "Liang Wang, Zhiwen Yu, Bin Guo",
            venue = "IEEE TMC",
            year = 2019,
            category = "Multi-Task Assignment",
            summary = "Spatiotemporal correlation aware multi-task assignment."
    )
    static class AnnotatedAlgoFactory extends AlgoFactoryAdapter {
        AnnotatedAlgoFactory(SystemResourceCollection resourceCollection) {
            super(resourceCollection);
        }
    }

    private CrowdKernel kernel;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testBuiltInAlgorithmsHaveMetadataWithoutPaperReference() {
        AlgorithmMetadata meta = kernel.getAlgorithmMetadata("T_Most");
        assertNotNull(meta);
        assertEquals("T_Most", meta.getName());
        assertFalse(meta.hasPaperReference());
        assertFalse(meta.isHasPaperReference());
        assertEquals("", meta.getPaperTitle());
        assertEquals(0, meta.getYear());
    }

    @Test
    void testSpiProviderPaperReferenceIsCapturedDuringInitial() {
        assertTrue(kernel.getRegisteredAlgorithms().contains(SpiAnnotatedTestAlgoProvider.ALGO_NAME));

        AlgorithmMetadata meta = kernel.getAlgorithmMetadata(SpiAnnotatedTestAlgoProvider.ALGO_NAME);
        assertNotNull(meta);
        assertTrue(meta.hasPaperReference());
        assertEquals(SpiAnnotatedTestAlgoProvider.ALGO_NAME, meta.getName());
        assertEquals("SPI Reference Verification Paper", meta.getPaperTitle());
        assertEquals("CrowdOS Test Group", meta.getAuthors());
        assertEquals("IEEE TMC", meta.getVenue());
        assertEquals(2024, meta.getYear());
        assertEquals("Test Verification", meta.getCategory());
        assertTrue(meta.getSummary().contains("AlgoFactoryProvider"));
    }

    @Test
    void testDynamicAlgoFactoryPaperReferenceIncludingSubclassInheritance() {
        kernel.registerAlgoFactory(
                "AnnotatedDirect",
                new AnnotatedAlgoFactory(kernel.getSystemResourceCollection())
        );
        // Anonymous subclass should inherit @PaperReference from superclass
        kernel.registerAlgoFactory(
                "AnnotatedSubclass",
                new AnnotatedAlgoFactory(kernel.getSystemResourceCollection()) {}
        );

        AlgorithmMetadata direct = kernel.getAlgorithmMetadata("AnnotatedDirect");
        assertNotNull(direct);
        assertTrue(direct.hasPaperReference());
        assertEquals("Heterogeneous Multi-Task Assignment in Mobile Crowdsensing", direct.getPaperTitle());
        assertEquals("Liang Wang, Zhiwen Yu, Bin Guo", direct.getAuthors());
        assertEquals("IEEE TMC", direct.getVenue());
        assertEquals(2019, direct.getYear());
        assertEquals("Multi-Task Assignment", direct.getCategory());

        AlgorithmMetadata sub = kernel.getAlgorithmMetadata("AnnotatedSubclass");
        assertNotNull(sub);
        assertTrue(sub.hasPaperReference());
        assertEquals(direct.getPaperTitle(), sub.getPaperTitle());
        assertEquals(direct.getYear(), sub.getYear());
    }

    @Test
    void testGetAllAlgorithmMetadataMatchesRegisteredAlgorithmsAndIsUnmodifiable() {
        Map<String, AlgorithmMetadata> all = kernel.getAllAlgorithmMetadata();
        assertEquals(kernel.getRegisteredAlgorithms(), all.keySet());
        assertTrue(all.containsKey("DefaultAlgo"));
        assertTrue(all.containsKey(SpiTestAlgoProvider.ALGO_NAME));
        assertTrue(all.containsKey(SpiAnnotatedTestAlgoProvider.ALGO_NAME));
        assertFalse(all.get(SpiTestAlgoProvider.ALGO_NAME).hasPaperReference());
        assertTrue(all.get(SpiAnnotatedTestAlgoProvider.ALGO_NAME).hasPaperReference());

        assertThrows(UnsupportedOperationException.class, () -> all.put("X", AlgorithmMetadata.withoutPaperReference("X")));
    }

    @Test
    void testUnknownOrNullAlgorithmReturnsNullMetadata() {
        assertNull(kernel.getAlgorithmMetadata("UnknownAlgoName"));
        assertNull(kernel.getAlgorithmMetadata(null));
    }

    @Test
    void testMetadataEndpointsRespectKernelInitializationGuard() {
        Kernel.shutdown();
        CrowdKernel uninitialized = Kernel.getKernel();
        assertThrows(UninitializedKernelException.class, () -> uninitialized.getAlgorithmMetadata("DefaultAlgo"));
        assertThrows(UninitializedKernelException.class, uninitialized::getAllAlgorithmMetadata);
    }

    @Test
    void testAlgorithmMetadataValidationAndEquality() {
        assertThrows(IllegalArgumentException.class, () -> AlgorithmMetadata.withoutPaperReference(null));
        assertThrows(IllegalArgumentException.class, () -> AlgorithmMetadata.withoutPaperReference("  "));

        AlgorithmMetadata m1 = AlgorithmMetadata.withoutPaperReference("Demo");
        AlgorithmMetadata m2 = AlgorithmMetadata.fromPaperReference("Demo", null);
        assertEquals(m1, m2);
        assertEquals(m1.hashCode(), m2.hashCode());
    }
}
