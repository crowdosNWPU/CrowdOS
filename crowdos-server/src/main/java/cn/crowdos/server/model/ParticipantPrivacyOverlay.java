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

/**
 * Per-participant true vs. Geo-DP perturbed coordinate overlay for spatial privacy visualization.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ParticipantPrivacyOverlay {

    private String participantId;
    private String displayName;
    private String nodeType;
    private double trueX;
    private double trueY;
    private double perturbedX;
    private double perturbedY;
    private double perturbationDistance;

    public ParticipantPrivacyOverlay() {
    }

    public ParticipantPrivacyOverlay(
            String participantId,
            String displayName,
            String nodeType,
            double trueX,
            double trueY,
            double perturbedX,
            double perturbedY,
            double perturbationDistance) {
        this.participantId = participantId;
        this.displayName = displayName;
        this.nodeType = nodeType;
        this.trueX = trueX;
        this.trueY = trueY;
        this.perturbedX = perturbedX;
        this.perturbedY = perturbedY;
        this.perturbationDistance = perturbationDistance;
    }

    public String getParticipantId() {
        return participantId;
    }

    public void setParticipantId(String participantId) {
        this.participantId = participantId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getNodeType() {
        return nodeType;
    }

    public void setNodeType(String nodeType) {
        this.nodeType = nodeType;
    }

    public double getTrueX() {
        return trueX;
    }

    public void setTrueX(double trueX) {
        this.trueX = trueX;
    }

    public double getTrueY() {
        return trueY;
    }

    public void setTrueY(double trueY) {
        this.trueY = trueY;
    }

    public double getPerturbedX() {
        return perturbedX;
    }

    public void setPerturbedX(double perturbedX) {
        this.perturbedX = perturbedX;
    }

    public double getPerturbedY() {
        return perturbedY;
    }

    public void setPerturbedY(double perturbedY) {
        this.perturbedY = perturbedY;
    }

    public double getPerturbationDistance() {
        return perturbationDistance;
    }

    public void setPerturbationDistance(double perturbationDistance) {
        this.perturbationDistance = perturbationDistance;
    }
}
