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
 * Full archived or active campaign record including its frozen system snapshot, media items,
 * submission review history, and experiment runs.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class CampaignDetail extends CampaignSummary {

    private String snapshotJson;
    private SystemSnapshotResponse snapshot;
    private List<MediaItemView> mediaItems = new ArrayList<>();
    private List<SubmissionReviewRecord> reviews = new ArrayList<>();
    private List<ExperimentRunRecord> experimentRuns = new ArrayList<>();

    public CampaignDetail() {
    }

    public CampaignDetail(CampaignSummary summary) {
        super(summary);
    }

    public String getSnapshotJson() {
        return snapshotJson;
    }

    public void setSnapshotJson(String snapshotJson) {
        this.snapshotJson = snapshotJson;
    }

    public SystemSnapshotResponse getSnapshot() {
        return snapshot;
    }

    public void setSnapshot(SystemSnapshotResponse snapshot) {
        this.snapshot = snapshot;
    }

    public List<MediaItemView> getMediaItems() {
        return mediaItems;
    }

    public void setMediaItems(List<MediaItemView> mediaItems) {
        this.mediaItems = mediaItems == null
                ? new ArrayList<MediaItemView>()
                : new ArrayList<>(mediaItems);
    }

    public List<SubmissionReviewRecord> getReviews() {
        return reviews;
    }

    public void setReviews(List<SubmissionReviewRecord> reviews) {
        this.reviews = reviews == null
                ? new ArrayList<SubmissionReviewRecord>()
                : new ArrayList<>(reviews);
    }

    public List<ExperimentRunRecord> getExperimentRuns() {
        return experimentRuns;
    }

    public void setExperimentRuns(List<ExperimentRunRecord> experimentRuns) {
        this.experimentRuns = experimentRuns == null
                ? new ArrayList<ExperimentRunRecord>()
                : new ArrayList<>(experimentRuns);
    }
}
