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
 * Response DTO describing current Geo-Indistinguishability (Geo-DP) location privacy settings,
 * theoretical/empirical displacement statistics, and per-participant overlays.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PrivacyConfigResponse {

    private boolean enabled;
    private double epsilon;
    private long seed;
    private double expectedPerturbationDistance;
    private double meanPerturbationDistance;
    private double maxPerturbationDistance;
    private List<ParticipantPrivacyOverlay> overlays = new ArrayList<>();

    public PrivacyConfigResponse() {
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public double getEpsilon() {
        return epsilon;
    }

    public void setEpsilon(double epsilon) {
        this.epsilon = epsilon;
    }

    public long getSeed() {
        return seed;
    }

    public void setSeed(long seed) {
        this.seed = seed;
    }

    public double getExpectedPerturbationDistance() {
        return expectedPerturbationDistance;
    }

    public void setExpectedPerturbationDistance(double expectedPerturbationDistance) {
        this.expectedPerturbationDistance = expectedPerturbationDistance;
    }

    public double getMeanPerturbationDistance() {
        return meanPerturbationDistance;
    }

    public void setMeanPerturbationDistance(double meanPerturbationDistance) {
        this.meanPerturbationDistance = meanPerturbationDistance;
    }

    public double getMaxPerturbationDistance() {
        return maxPerturbationDistance;
    }

    public void setMaxPerturbationDistance(double maxPerturbationDistance) {
        this.maxPerturbationDistance = maxPerturbationDistance;
    }

    public List<ParticipantPrivacyOverlay> getOverlays() {
        return overlays;
    }

    public void setOverlays(List<ParticipantPrivacyOverlay> overlays) {
        this.overlays = overlays == null
                ? new ArrayList<ParticipantPrivacyOverlay>()
                : new ArrayList<>(overlays);
    }
}
