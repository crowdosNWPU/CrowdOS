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
package cn.crowdos.simsys.dataset;

import cn.crowdos.simsys.scenario.ScenarioSpec;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Adapter interface converting real-world trajectory or check-in datasets into validated
 * CrowdOS {@link ScenarioSpec} instances.
 */
public interface RealDatasetAdapter {

    /**
     * Returns the dataset format handled by this adapter.
     *
     * @return supported {@link DatasetFormat}
     */
    DatasetFormat getFormat();

    /**
     * Loads and converts a dataset file (or directory, where supported) into a {@link ScenarioSpec}.
     *
     * @param inputPath path to dataset file or directory
     * @param options   import options (uses {@link DatasetImportOptions#defaultOptions()} if null)
     * @return validated {@link ScenarioSpec}
     * @throws IOException if reading from disk fails
     */
    ScenarioSpec load(Path inputPath, DatasetImportOptions options) throws IOException;

    /**
     * Parses raw UTF-8 dataset text content into a {@link ScenarioSpec}.
     *
     * @param rawContent raw dataset file content
     * @param options    import options (uses {@link DatasetImportOptions#defaultOptions()} if null)
     * @return validated {@link ScenarioSpec}
     */
    ScenarioSpec parse(String rawContent, DatasetImportOptions options);

    /**
     * Convenience overload loading a path with default options.
     *
     * @param inputPath path to dataset file or directory
     * @return validated {@link ScenarioSpec}
     * @throws IOException if reading fails
     */
    default ScenarioSpec load(Path inputPath) throws IOException {
        return load(inputPath, DatasetImportOptions.defaultOptions());
    }

    /**
     * Convenience overload parsing raw content with default options.
     *
     * @param rawContent raw dataset content
     * @return validated {@link ScenarioSpec}
     */
    default ScenarioSpec parse(String rawContent) {
        return parse(rawContent, DatasetImportOptions.defaultOptions());
    }
}
