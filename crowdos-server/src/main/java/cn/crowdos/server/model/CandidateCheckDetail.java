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
 * Per-participant eligibility diagnostic detailing why a candidate worker was accepted or rejected
 * during dispatch for a specific task.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class CandidateCheckDetail {

    private String participantId;
    private String participantName;
    private boolean eligible;
    private List<String> reasons = new ArrayList<>();

    public CandidateCheckDetail() {
    }

    public CandidateCheckDetail(
            String participantId,
            String participantName,
            boolean eligible,
            List<String> reasons) {
        this.participantId = participantId;
        this.participantName = participantName;
        this.eligible = eligible;
        setReasons(reasons);
    }

    public String getParticipantId() {
        return participantId;
    }

    public void setParticipantId(String participantId) {
        this.participantId = participantId;
    }

    public String getParticipantName() {
        return participantName;
    }

    public void setParticipantName(String participantName) {
        this.participantName = participantName;
    }

    public boolean isEligible() {
        return eligible;
    }

    public void setEligible(boolean eligible) {
        this.eligible = eligible;
    }

    public List<String> getReasons() {
        return reasons;
    }

    public void setReasons(List<String> reasons) {
        this.reasons = reasons == null ? new ArrayList<String>() : new ArrayList<>(reasons);
    }
}
