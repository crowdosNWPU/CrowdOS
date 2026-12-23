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

import cn.crowdos.simsys.benchmark.BenchmarkReport;

/**
 * Wrapper carrying both the structured {@link BenchmarkReport} and its rendered output string.
 */
public final class BenchmarkRunOutput {

    private final BenchmarkReport report;
    private final String format;
    private final String formattedContent;
    private final String outputPath;

    public BenchmarkRunOutput(
            BenchmarkReport report,
            String format,
            String formattedContent,
            String outputPath) {
        this.report = report;
        this.format = format;
        this.formattedContent = formattedContent;
        this.outputPath = outputPath;
    }

    public BenchmarkReport getReport() {
        return report;
    }

    public String getFormat() {
        return format;
    }

    public String getFormattedContent() {
        return formattedContent;
    }

    public String getOutputPath() {
        return outputPath;
    }
}
