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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Request DTO for running a multi-seed 1D parameter sensitivity sweep via
 * {@code POST /api/v1/experiments/sweep}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ParameterSweepRequest {

    private String parameter;
    private List<Double> values = new ArrayList<>();
    private List<String> algorithms = new ArrayList<>();
    private String preset = "CAMPUS_MCS";
    private String dataset;
    private Boolean useCurrentCanvas = Boolean.FALSE;
    private Long seed = Long.valueOf(42L);
    private Integer seedsPerPoint = Integer.valueOf(3);
    private Integer timeSlots = Integer.valueOf(1);
    private Boolean enableReliability = Boolean.TRUE;
    private Boolean enableNoise = Boolean.FALSE;
    private String metric = "completionRate";

    public ParameterSweepRequest() {
    }

    public String getParameter() {
        return parameter;
    }

    public void setParameter(String parameter) {
        this.parameter = parameter;
    }

    public List<Double> getValues() {
        return values;
    }

    public void setValues(List<Double> values) {
        this.values = values == null
                ? new ArrayList<Double>()
                : new ArrayList<>(values);
    }

    public List<String> getAlgorithms() {
        return algorithms;
    }

    public void setAlgorithms(List<String> algorithms) {
        this.algorithms = algorithms == null
                ? new ArrayList<String>()
                : new ArrayList<>(algorithms);
    }

    public String getPreset() {
        return preset;
    }

    public void setPreset(String preset) {
        this.preset = preset;
    }

    public String getDataset() {
        return dataset;
    }

    public void setDataset(String dataset) {
        this.dataset = dataset;
    }

    public Boolean getUseCurrentCanvas() {
        return useCurrentCanvas;
    }

    public void setUseCurrentCanvas(Boolean useCurrentCanvas) {
        this.useCurrentCanvas = useCurrentCanvas;
    }

    public Long getSeed() {
        return seed;
    }

    public void setSeed(Long seed) {
        this.seed = seed;
    }

    public Integer getSeedsPerPoint() {
        return seedsPerPoint;
    }

    public void setSeedsPerPoint(Integer seedsPerPoint) {
        this.seedsPerPoint = seedsPerPoint;
    }

    public Integer getTimeSlots() {
        return timeSlots;
    }

    public void setTimeSlots(Integer timeSlots) {
        this.timeSlots = timeSlots;
    }

    public Boolean getEnableReliability() {
        return enableReliability;
    }

    public void setEnableReliability(Boolean enableReliability) {
        this.enableReliability = enableReliability;
    }

    public Boolean getEnableNoise() {
        return enableNoise;
    }

    public void setEnableNoise(Boolean enableNoise) {
        this.enableNoise = enableNoise;
    }

    public String getMetric() {
        return metric;
    }

    public void setMetric(String metric) {
        this.metric = metric;
    }
}
