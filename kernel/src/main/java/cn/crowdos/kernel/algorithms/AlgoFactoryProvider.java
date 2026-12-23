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
 * Service Provider Interface (SPI) for discovering and registering custom {@link AlgoFactory} plugins.
 *
 * <p>External jars can register custom scheduling algorithms automatically by implementing this interface
 * and declaring the implementation class name in
 * {@code META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider}.</p>
 */
public interface AlgoFactoryProvider {

    /**
     * Unique algorithm name used with {@link cn.crowdos.kernel.CrowdKernel#algoSelect(String)}.
     *
     * @return non-blank algorithm identifier
     */
    String getName();

    /**
     * Create an {@link AlgoFactory} bound to the given {@link SystemResourceCollection}.
     *
     * @param resourceCollection kernel system resources
     * @return configured algorithm factory instance
     */
    AlgoFactory create(SystemResourceCollection resourceCollection);
}
