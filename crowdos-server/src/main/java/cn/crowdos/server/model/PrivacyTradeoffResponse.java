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
 * Response DTO containing Geo-DP privacy-utility tradeoff curve points and a standalone XML SVG chart.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PrivacyTradeoffResponse {

    private String algorithm;
    private String preset;
    private long seed;
    private int seedsPerPoint;
    private List<PrivacyTradeoffPoint> points = new ArrayList<>();
    private String svg;

    public PrivacyTradeoffResponse() {
    }

    public String getAlgorithm() {
        return algorithm;
    }

    public void setAlgorithm(String algorithm) {
        this.algorithm = algorithm;
    }

    public String getPreset() {
        return preset;
    }

    public void setPreset(String preset) {
        this.preset = preset;
    }

    public long getSeed() {
        return seed;
    }

    public void setSeed(long seed) {
        this.seed = seed;
    }

    public int getSeedsPerPoint() {
        return seedsPerPoint;
    }

    public void setSeedsPerPoint(int seedsPerPoint) {
        this.seedsPerPoint = seedsPerPoint;
    }

    public List<PrivacyTradeoffPoint> getPoints() {
        return points;
    }

    public void setPoints(List<PrivacyTradeoffPoint> points) {
        this.points = points == null
                ? new ArrayList<PrivacyTradeoffPoint>()
                : new ArrayList<>(points);
    }

    public String getSvg() {
        return svg;
    }

    public void setSvg(String svg) {
        this.svg = svg;
    }
}
