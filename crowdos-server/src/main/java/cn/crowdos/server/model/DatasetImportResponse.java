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
package cn.crowdos.server.model;

import cn.crowdos.simsys.scenario.ScenarioSpec;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Response DTO returned by {@code POST /api/v1/datasets/import} containing the parsed
 * {@link ScenarioSpec} and optional live canvas snapshot when {@code loadToCanvas} is enabled.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DatasetImportResponse {

    private String datasetId;
    private String format;
    private ScenarioSpec scenario;
    private boolean loadedToCanvas;
    private SystemSnapshotResponse snapshot;

    public DatasetImportResponse() {
    }

    public String getDatasetId() {
        return datasetId;
    }

    public void setDatasetId(String datasetId) {
        this.datasetId = datasetId;
    }

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public ScenarioSpec getScenario() {
        return scenario;
    }

    public void setScenario(ScenarioSpec scenario) {
        this.scenario = scenario;
    }

    public boolean isLoadedToCanvas() {
        return loadedToCanvas;
    }

    public void setLoadedToCanvas(boolean loadedToCanvas) {
        this.loadedToCanvas = loadedToCanvas;
    }

    public SystemSnapshotResponse getSnapshot() {
        return snapshot;
    }

    public void setSnapshot(SystemSnapshotResponse snapshot) {
        this.snapshot = snapshot;
    }
}
