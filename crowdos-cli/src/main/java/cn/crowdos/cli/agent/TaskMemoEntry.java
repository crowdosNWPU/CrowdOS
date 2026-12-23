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
package cn.crowdos.cli.agent;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Persistent task memoization record inspired by Wang, Cui, Zhang, Zheng, Guo, Yu,
 * <em>MeCo: Enhancing LLM-Empowered Multi-Robot Collaboration via Similar Task Memoization</em>
 * (AAMAS 2026).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class TaskMemoEntry {

    private String id;
    private String intent;
    private String actionType;
    private Set<String> featureTags = new LinkedHashSet<>();
    private String preset;
    private String recommendedAlgorithm;
    private List<String> toolSequence = new ArrayList<>();
    private String summary;
    private int hitCount = 1;
    private long createdAtEpochMs;
    private long lastUsedAtEpochMs;

    public TaskMemoEntry() {
    }

    public TaskMemoEntry(
            String id,
            String intent,
            String actionType,
            Set<String> featureTags,
            String preset,
            String recommendedAlgorithm,
            List<String> toolSequence,
            String summary,
            int hitCount,
            long createdAtEpochMs,
            long lastUsedAtEpochMs) {
        this.id = id;
        this.intent = intent;
        this.actionType = actionType;
        setFeatureTags(featureTags);
        this.preset = preset;
        this.recommendedAlgorithm = recommendedAlgorithm;
        setToolSequence(toolSequence);
        this.summary = summary;
        this.hitCount = Math.max(1, hitCount);
        this.createdAtEpochMs = createdAtEpochMs;
        this.lastUsedAtEpochMs = lastUsedAtEpochMs;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getIntent() {
        return intent;
    }

    public void setIntent(String intent) {
        this.intent = intent;
    }

    public String getActionType() {
        return actionType;
    }

    public void setActionType(String actionType) {
        this.actionType = actionType;
    }

    public Set<String> getFeatureTags() {
        return Collections.unmodifiableSet(featureTags);
    }

    public void setFeatureTags(Set<String> featureTags) {
        Set<String> normalized = new LinkedHashSet<>();
        if (featureTags != null) {
            for (String tag : featureTags) {
                if (tag != null && !tag.trim().isEmpty()) {
                    normalized.add(tag.trim().toLowerCase());
                }
            }
        }
        this.featureTags = normalized;
    }

    public String getPreset() {
        return preset;
    }

    public void setPreset(String preset) {
        this.preset = preset;
    }

    public String getRecommendedAlgorithm() {
        return recommendedAlgorithm;
    }

    public void setRecommendedAlgorithm(String recommendedAlgorithm) {
        this.recommendedAlgorithm = recommendedAlgorithm;
    }

    public List<String> getToolSequence() {
        return Collections.unmodifiableList(toolSequence);
    }

    public void setToolSequence(List<String> toolSequence) {
        this.toolSequence = toolSequence == null
                ? new ArrayList<String>()
                : new ArrayList<>(toolSequence);
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public int getHitCount() {
        return hitCount;
    }

    public void setHitCount(int hitCount) {
        this.hitCount = Math.max(0, hitCount);
    }

    public void incrementHitCount(long timestampMs) {
        this.hitCount++;
        this.lastUsedAtEpochMs = timestampMs;
    }

    public long getCreatedAtEpochMs() {
        return createdAtEpochMs;
    }

    public void setCreatedAtEpochMs(long createdAtEpochMs) {
        this.createdAtEpochMs = createdAtEpochMs;
    }

    public long getLastUsedAtEpochMs() {
        return lastUsedAtEpochMs;
    }

    public void setLastUsedAtEpochMs(long lastUsedAtEpochMs) {
        this.lastUsedAtEpochMs = lastUsedAtEpochMs;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TaskMemoEntry)) return false;
        TaskMemoEntry that = (TaskMemoEntry) o;
        return hitCount == that.hitCount
                && createdAtEpochMs == that.createdAtEpochMs
                && lastUsedAtEpochMs == that.lastUsedAtEpochMs
                && Objects.equals(id, that.id)
                && Objects.equals(intent, that.intent)
                && Objects.equals(actionType, that.actionType)
                && Objects.equals(featureTags, that.featureTags)
                && Objects.equals(preset, that.preset)
                && Objects.equals(recommendedAlgorithm, that.recommendedAlgorithm)
                && Objects.equals(toolSequence, that.toolSequence)
                && Objects.equals(summary, that.summary);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                id, intent, actionType, featureTags, preset, recommendedAlgorithm,
                toolSequence, summary, hitCount, createdAtEpochMs, lastUsedAtEpochMs
        );
    }
}
