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
package cn.crowdos.cli.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Summary of a scaffolded standalone CrowdOS SPI algorithm plugin project.
 */
public final class ScaffoldResult {

    private final String algorithmName;
    private final String packageName;
    private final String outputDir;
    private final List<String> generatedFiles;

    public ScaffoldResult(
            String algorithmName,
            String packageName,
            String outputDir,
            List<String> generatedFiles) {
        this.algorithmName = algorithmName;
        this.packageName = packageName;
        this.outputDir = outputDir;
        this.generatedFiles = generatedFiles == null
                ? Collections.<String>emptyList()
                : Collections.unmodifiableList(new ArrayList<>(generatedFiles));
    }

    public String getAlgorithmName() {
        return algorithmName;
    }

    public String getPackageName() {
        return packageName;
    }

    public String getOutputDir() {
        return outputDir;
    }

    public List<String> getGeneratedFiles() {
        return generatedFiles;
    }
}
