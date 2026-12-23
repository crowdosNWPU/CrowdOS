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
package cn.crowdos.aaas.web;

import cn.crowdos.aaas.registry.AlgorithmCatalog;

import java.util.ArrayList;
import java.util.List;

/**
 * Response DTO for {@code GET /api/v1/algorithms}.
 */
public class AlgorithmListResponse {

    private String version;
    private String activeAlgorithm;
    private int totalCount;
    private int paperAlgorithmCount;
    private List<AlgorithmCatalog.AlgorithmEntry> algorithms = new ArrayList<>();

    public AlgorithmListResponse() {
    }

    public AlgorithmListResponse(
            String version,
            String activeAlgorithm,
            int totalCount,
            int paperAlgorithmCount,
            List<AlgorithmCatalog.AlgorithmEntry> algorithms) {
        this.version = version;
        this.activeAlgorithm = activeAlgorithm;
        this.totalCount = totalCount;
        this.paperAlgorithmCount = paperAlgorithmCount;
        this.algorithms = algorithms == null
                ? new ArrayList<AlgorithmCatalog.AlgorithmEntry>()
                : new ArrayList<>(algorithms);
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public String getActiveAlgorithm() {
        return activeAlgorithm;
    }

    public void setActiveAlgorithm(String activeAlgorithm) {
        this.activeAlgorithm = activeAlgorithm;
    }

    public int getTotalCount() {
        return totalCount;
    }

    public void setTotalCount(int totalCount) {
        this.totalCount = totalCount;
    }

    public int getPaperAlgorithmCount() {
        return paperAlgorithmCount;
    }

    public void setPaperAlgorithmCount(int paperAlgorithmCount) {
        this.paperAlgorithmCount = paperAlgorithmCount;
    }

    public List<AlgorithmCatalog.AlgorithmEntry> getAlgorithms() {
        return algorithms;
    }

    public void setAlgorithms(List<AlgorithmCatalog.AlgorithmEntry> algorithms) {
        this.algorithms = algorithms == null
                ? new ArrayList<AlgorithmCatalog.AlgorithmEntry>()
                : new ArrayList<>(algorithms);
    }
}
