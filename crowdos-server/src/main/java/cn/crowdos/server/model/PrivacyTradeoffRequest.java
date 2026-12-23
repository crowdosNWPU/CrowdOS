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
 * Request DTO for evaluating the Geo-DP privacy-utility tradeoff curve
 * via {@code POST /api/v1/privacy/tradeoff}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PrivacyTradeoffRequest {

    private List<Double> epsilons;
    private String algorithm;
    private String preset;
    private Long seed;
    private Integer seedsPerPoint;

    public PrivacyTradeoffRequest() {
    }

    public List<Double> getEpsilons() {
        return epsilons;
    }

    public void setEpsilons(List<Double> epsilons) {
        this.epsilons = epsilons == null ? null : new ArrayList<>(epsilons);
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
}
