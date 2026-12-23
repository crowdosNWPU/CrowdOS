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
package cn.crowdos.server.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Request DTO for spawning virtual crowd workers via {@code POST /api/v1/hybrid/spawn}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class HybridSpawnRequest {

    private Integer count = Integer.valueOf(5);
    private Long seed;
    private Double maliciousRatio = Double.valueOf(0.15);
    private Double minReliability = Double.valueOf(0.7);
    private Double maxReliability = Double.valueOf(0.98);
    private String nodeType;

    public HybridSpawnRequest() {
    }

    public Integer getCount() {
        return count;
    }

    public void setCount(Integer count) {
        this.count = count;
    }

    public Long getSeed() {
        return seed;
    }

    public void setSeed(Long seed) {
        this.seed = seed;
    }

    public Double getMaliciousRatio() {
        return maliciousRatio;
    }

    public void setMaliciousRatio(Double maliciousRatio) {
        this.maliciousRatio = maliciousRatio;
    }

    public Double getMinReliability() {
        return minReliability;
    }

    public void setMinReliability(Double minReliability) {
        this.minReliability = minReliability;
    }

    public Double getMaxReliability() {
        return maxReliability;
    }

    public void setMaxReliability(Double maxReliability) {
        this.maxReliability = maxReliability;
    }

    public String getNodeType() {
        return nodeType;
    }

    public void setNodeType(String nodeType) {
        this.nodeType = nodeType;
    }
}
