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
package cn.crowdos.server.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Self-contained JSON-backed MeCo-style task memoization store for {@code crowdos-server}
 * (inspired by Wang et al., AAMAS 2026), with zero dependency on {@code crowdos-cli}.
 *
 * <p>Persists bilingual CN/EN task feature tags, action types, recommended algorithms,
 * and hit counts atomically to {@code ${crowdos.server.memo-file}}.</p>
 */
public class ServerTaskMemoStore {

    private static final Logger LOGGER = LoggerFactory.getLogger(ServerTaskMemoStore.class);

    private static final Set<String> STOP_WORDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "a", "an", "the", "for", "of", "to", "in", "on", "with", "and", "or", "is", "are",
            "be", "do", "me", "my", "please", "can", "you", "i", "we", "use", "using", "run",
            "what", "which", "how", "best", "should", "need", "want", "tell", "give"
    )));

    private static final Map<String, List<String>> DOMAIN_SYNONYMS = buildDomainSynonyms();

    private final Path memoFile;
    private final ObjectMapper mapper;
    private final List<MemoEntry> entries = new ArrayList<>();

    public ServerTaskMemoStore(Path memoFile) {
        if (memoFile == null) {
            throw new IllegalArgumentException("memoFile must not be null");
        }
        this.memoFile = memoFile.toAbsolutePath().normalize();
        this.mapper = new ObjectMapper()
                .enable(SerializationFeature.INDENT_OUTPUT)
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        loadIfExists();
    }

    public Path getMemoFile() {
        return memoFile;
    }

    public synchronized void loadIfExists() {
        entries.clear();
        if (!Files.exists(memoFile)) {
            return;
        }
        try {
            if (Files.isDirectory(memoFile) || Files.size(memoFile) == 0L) {
                return;
            }
            byte[] bytes = Files.readAllBytes(memoFile);
            String json = new String(bytes, StandardCharsets.UTF_8).trim();
            if (json.isEmpty()) {
                return;
            }
            List<MemoEntry> loaded = mapper.readValue(json, new TypeReference<List<MemoEntry>>() {
            });
            if (loaded != null) {
                entries.addAll(loaded);
            }
        } catch (IOException | RuntimeException ex) {
            LOGGER.warn("Ignoring unreadable or corrupt memo file {}: {}", memoFile, ex.getMessage());
        }
    }

    public synchronized void clear() {
        entries.clear();
        saveQuietly();
    }

    public synchronized int size() {
        return entries.size();
    }

    public synchronized List<MemoEntry> listAll() {
        return Collections.unmodifiableList(new ArrayList<>(entries));
    }

    /**
     * Recalls the highest-similarity memo entry meeting {@code threshold}, increments its
     * persistent hit counter, and saves to disk.
     *
     * @param query     user prompt
     * @param threshold minimum Jaccard similarity in {@code [0.0, 1.0]}
     * @return optional best match
     */
    public synchronized Optional<MemoMatch> recallBest(String query, double threshold) {
        Set<String> queryTags = extractFeatureTags(query);
        if (queryTags.isEmpty() || entries.isEmpty()) {
            return Optional.empty();
        }
        String normalizedQuery = normalizeText(query);
        List<MemoMatch> matches = new ArrayList<>();

        for (MemoEntry entry : entries) {
            double sim;
            String normalizedIntent = normalizeText(entry.getIntent());
            if (!normalizedQuery.isEmpty() && normalizedQuery.equals(normalizedIntent)) {
                sim = 1.0;
            } else {
                Set<String> intentTags = extractFeatureTags(entry.getIntent());
                double simIntent = jaccardSimilarity(queryTags, intentTags);
                double simStored = jaccardSimilarity(queryTags, entry.getFeatureTags());
                sim = Math.max(simIntent, simStored);
            }
            if (sim >= threshold) {
                matches.add(new MemoMatch(entry, sim));
            }
        }

        if (matches.isEmpty()) {
            return Optional.empty();
        }

        Collections.sort(matches, new Comparator<MemoMatch>() {
            @Override
            public int compare(MemoMatch a, MemoMatch b) {
                int cmp = Double.compare(b.getSimilarity(), a.getSimilarity());
                if (cmp != 0) {
                    return cmp;
                }
                return Integer.compare(b.getEntry().getHitCount(), a.getEntry().getHitCount());
            }
        });

        MemoMatch best = matches.get(0);
        best.getEntry().incrementHitCount(System.currentTimeMillis());
        saveQuietly();
        return Optional.of(best);
    }

    /**
     * Records a new task execution into the memo store with initial {@code hitCount = 0}
     * (incremented on subsequent recalls) and persists atomically to disk.
     */
    public synchronized MemoEntry record(
            String intent,
            String actionType,
            String recommendedAlgorithm,
            String preset,
            String toolUsed,
            String replySummary) {
        long now = System.currentTimeMillis();
        Set<String> tags = new LinkedHashSet<>(extractFeatureTags(intent));
        if (actionType != null && !actionType.trim().isEmpty()) {
            tags.add(actionType.trim().toLowerCase(Locale.ROOT));
        }
        if (recommendedAlgorithm != null && !recommendedAlgorithm.trim().isEmpty()) {
            tags.add(recommendedAlgorithm.trim().toLowerCase(Locale.ROOT));
        }
        if (preset != null && !preset.trim().isEmpty()) {
            tags.add(preset.trim().toLowerCase(Locale.ROOT));
        }

        MemoEntry created = new MemoEntry();
        created.setId(UUID.randomUUID().toString());
        created.setIntent(intent == null ? "" : intent.trim());
        created.setActionType(actionType == null ? "general" : actionType.trim());
        created.setFeatureTags(tags);
        created.setRecommendedAlgorithm(recommendedAlgorithm);
        created.setPreset(preset);
        created.setToolUsed(toolUsed);
        created.setReplySummary(replySummary == null ? "" : replySummary.trim());
        created.setHitCount(0);
        created.setCreatedAtEpochMs(now);
        created.setLastUsedAtEpochMs(now);

        entries.add(created);
        saveQuietly();
        return created;
    }

    public static Set<String> extractFeatureTags(String text) {
        if (text == null || text.trim().isEmpty()) {
            return Collections.emptySet();
        }
        String lower = text.toLowerCase(Locale.ROOT);
        Set<String> tags = new LinkedHashSet<>();

        for (Map.Entry<String, List<String>> entry : DOMAIN_SYNONYMS.entrySet()) {
            for (String kw : entry.getValue()) {
                if (lower.contains(kw)) {
                    tags.add(entry.getKey());
                    break;
                }
            }
        }

        String[] parts = lower.split("[^a-z0-9_\\-]+");
        for (String token : parts) {
            if (token.length() >= 2 && !STOP_WORDS.contains(token)) {
                tags.add(token);
            }
        }
        return tags;
    }

    public static double jaccardSimilarity(Set<String> a, Set<String> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
            return 0.0;
        }
        int inter = 0;
        for (String item : a) {
            if (b.contains(item)) {
                inter++;
            }
        }
        int union = a.size() + b.size() - inter;
        return union == 0 ? 0.0 : ((double) inter / (double) union);
    }

    private void saveQuietly() {
        Path parent = memoFile.getParent();
        Path tmp = null;
        try {
            if (parent != null && !Files.exists(parent)) {
                Files.createDirectories(parent);
            }
            tmp = Files.createTempFile(parent, memoFile.getFileName().toString() + ".", ".tmp");
            String json = mapper.writeValueAsString(entries);
            Files.write(tmp, json.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmp, memoFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException fallback) {
                Files.move(tmp, memoFile, StandardCopyOption.REPLACE_EXISTING);
            }
            tmp = null;
        } catch (IOException ex) {
            LOGGER.warn("Failed to persist server memo file {}: {}", memoFile, ex.getMessage());
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // Best-effort cleanup
                }
            }
        }
    }

    private static String normalizeText(String text) {
        if (text == null) {
            return "";
        }
        return text.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static Map<String, List<String>> buildDomainSynonyms() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("dag", Arrays.asList("dag", "depend", "workflow", "precedence", "compactdag", "依赖", "工作流", "任务图", "前置"));
        map.put("multi-skill", Arrays.asList("multi-skill", "multiskill", "skill", "onlinemultiskill", "team", "技能", "多技能", "协作团队"));
        map.put("robust", Arrays.asList("robust", "dropout", "reliab", "backup", "redundant", "robustta", "鲁棒", "爽约", "可靠", "冗余", "容错"));
        map.put("auction", Arrays.asList("auction", "privacy", "truthful", "incentive", "differential", "bid", "privacytruthfulauction", "拍卖", "隐私", "激励", "真实性", "差分隐私", "报价"));
        map.put("spatiotemporal", Arrays.asList("spatiotemporal", "correlat", "stcorrelatedmta", "budget", "hotspot", "cluster", "时空", "相关", "预算", "热点"));
        map.put("trajectory", Arrays.asList("trajectory", "opportunistic", "detour", "taskme", "fpmt", "mpmt", "轨迹", "顺路", "绕路", "主动移动"));
        map.put("benchmark", Arrays.asList("benchmark", "compare", "comparison", "experiment", "基准", "对比", "评测", "仿真", "实验"));
        map.put("preset", Arrays.asList("preset", "scenario", "load", "campus", "预设", "场景", "加载"));
        map.put("dispatch", Arrays.asList("dispatch", "assign", "schedule", "派单", "分配", "调度"));
        map.put("snapshot", Arrays.asList("snapshot", "status", "summary", "health", "总结", "状态", "概况", "健康"));
        map.put("list", Arrays.asList("list", "catalog", "papers", "列出", "算法列表", "论文列表", "有哪些算法"));
        map.put("recommend", Arrays.asList("recommend", "suggest", "choose", "which", "推荐", "选什么算法", "用什么算法", "适合", "顶刊"));
        map.put("algorithm", Arrays.asList("algorithm", "algo", "算法"));
        return Collections.unmodifiableMap(map);
    }

    /**
     * Matched memo entry paired with its similarity score.
     */
    public static final class MemoMatch {
        private final MemoEntry entry;
        private final double similarity;

        public MemoMatch(MemoEntry entry, double similarity) {
            this.entry = entry;
            this.similarity = similarity;
        }

        public MemoEntry getEntry() {
            return entry;
        }

        public double getSimilarity() {
            return similarity;
        }
    }

    /**
     * Serializable task memoization record.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MemoEntry {
        private String id;
        private String intent;
        private String actionType;
        private Set<String> featureTags = new LinkedHashSet<>();
        private String recommendedAlgorithm;
        private String preset;
        private String toolUsed;
        private String replySummary;
        private int hitCount;
        private long createdAtEpochMs;
        private long lastUsedAtEpochMs;

        public MemoEntry() {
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
                        normalized.add(tag.trim().toLowerCase(Locale.ROOT));
                    }
                }
            }
            this.featureTags = normalized;
        }

        public String getRecommendedAlgorithm() {
            return recommendedAlgorithm;
        }

        public void setRecommendedAlgorithm(String recommendedAlgorithm) {
            this.recommendedAlgorithm = recommendedAlgorithm;
        }

        public String getPreset() {
            return preset;
        }

        public void setPreset(String preset) {
            this.preset = preset;
        }

        public String getToolUsed() {
            return toolUsed;
        }

        public void setToolUsed(String toolUsed) {
            this.toolUsed = toolUsed;
        }

        public String getReplySummary() {
            return replySummary;
        }

        public void setReplySummary(String replySummary) {
            this.replySummary = replySummary;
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
    }
}
