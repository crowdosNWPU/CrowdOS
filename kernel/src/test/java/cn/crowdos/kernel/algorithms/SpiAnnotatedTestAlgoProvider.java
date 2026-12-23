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

import cn.crowdos.kernel.system.SystemResourceCollection;

/**
 * Test SPI provider carrying {@link PaperReference} to verify automatic SPI metadata capture.
 */
@PaperReference(
        title = "SPI Reference Verification Paper",
        authors = "CrowdOS Test Group",
        venue = "IEEE TMC",
        year = 2024,
        category = "Test Verification",
        summary = "Verifies that Kernel captures @PaperReference from AlgoFactoryProvider during SPI loading."
)
public class SpiAnnotatedTestAlgoProvider implements AlgoFactoryProvider {

    public static final String ALGO_NAME = "SpiAnnotatedTestAlgo";

    @Override
    public String getName() {
        return ALGO_NAME;
    }

    @Override
    public AlgoFactory create(SystemResourceCollection resourceCollection) {
        return new AlgoFactoryAdapter(resourceCollection);
    }
}
