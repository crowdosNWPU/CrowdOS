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

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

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
 * Local JSON-backed Task Memoization store inspired by <em>MeCo</em> (Wang et al., AAMAS 2026).
 *
 * <p>Persists verified task intents, normalized constraint/domain feature tags, recommended
 * algorithms, presets, tool sequences, and summaries. Supports bilingual CN/EN feature extraction,
 * Jaccard similarity recall ({@link #findSimilar(String, double)}), and persistent hit-count tracking.</p>
 */
public class TaskMemoStore {

    private static final Set<String> STOP_WORDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "a", "an", "the", "for", "of", "to", "in", "on", "with", "and", "or", "is", "are",
            "be", "do", "me", "my", "please", "can", "you", "i", "we", "use", "using", "run",
            "what", "which", "how", "best", "should", "need", "want"
    )));

    private static final Map<String, List<String>> DOMAIN_SYNONYMS = buildDomainSynonyms();

    private final Path memoFile;
    private final ObjectMapper mapper;
    private final List<TaskMemoEntry> entries = new ArrayList<>();

    /**
     * Match pair combining a recalled {@link TaskMemoEntry} and its Jaccard similarity score.
     */
    public static final class MemoMatch {
        private final TaskMemoEntry entry;
        private final double similarity;

        public MemoMatch(TaskMemoEntry entry, double similarity) {
            this.entry = entry;
            this.similarity = similarity;
        }

        public TaskMemoEntry getEntry() {
            return entry;
        }

        public double getSimilarity() {
            return similarity;
        }
    }

    public TaskMemoStore(Path memoFile) {
        if (memoFile == null) {
            throw new IllegalArgumentException("memoFile must not be null");
        }
        this.memoFile = memoFile;
        this.mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
        loadIfExists();
    }

    public Path getMemoFile() {
        return memoFile;
    }

    /**
     * Reloads entries from the backing JSON file if it exists.
     */
    public synchronized void loadIfExists() {
        entries.clear();
        if (!Files.exists(memoFile)) {
            return;
        }
        try {
            byte[] bytes = Files.readAllBytes(memoFile);
            String json = new String(bytes, StandardCharsets.UTF_8).trim();
            if (json.isEmpty()) {
                return;
            }
            List<TaskMemoEntry> loaded = mapper.readValue(json, new TypeReference<List<TaskMemoEntry>>() {
            });
            if (loaded != null) {
                entries.addAll(loaded);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load TaskMemoStore from " + memoFile + ": " + e.getMessage(), e);
        }
    }

    /**
     * Persists all memo entries atomically to the backing JSON file.
     *
     * @throws IOException if writing fails
     */
    public synchronized void save() throws IOException {
        Path parent = memoFile.toAbsolutePath().normalize().getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
        String json = mapper.writeValueAsString(entries);
        Path tmp = parent == null
                ? memoFile.resolveSibling(memoFile.getFileName().toString() + ".tmp")
                : parent.resolve(memoFile.getFileName().toString() + "." + UUID.randomUUID().toString() + ".tmp");
        Files.write(tmp, json.getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(tmp, memoFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicUnsupported) {
            Files.move(tmp, memoFile, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Records a verified task execution into the memo store and persists to disk.
     *
     * <p>If an existing entry matches the same action type, normalized tags, preset, and
     * recommended algorithm, updates it in place and increments its hit count.</p>
     *
     * @param intent               original user intent/query
     * @param actionType           normalized action category
     * @param extraTags            additional domain tags (merged with auto-extracted tags)
     * @param preset               optional scenario preset
     * @param recommendedAlgorithm optional recommended or executed algorithm name
     * @param toolSequence         ordered tool names executed
     * @param summary              concise verified outcome summary
     * @return stored or updated {@link TaskMemoEntry}
     */
    public synchronized TaskMemoEntry record(
            String intent,
            String actionType,
            Set<String> extraTags,
            String preset,
            String recommendedAlgorithm,
            List<String> toolSequence,
            String summary) {
        long now = System.currentTimeMillis();
        Set<String> tags = extractFeatureTags(intent);
        if (extraTags != null) {
            for (String t : extraTags) {
                if (t != null && !t.trim().isEmpty()) {
                    tags.add(t.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        if (preset != null && !preset.trim().isEmpty()) {
            tags.add(preset.trim().toLowerCase(Locale.ROOT));
        }
        if (recommendedAlgorithm != null && !recommendedAlgorithm.trim().isEmpty()) {
            tags.add(recommendedAlgorithm.trim().toLowerCase(Locale.ROOT));
        }
        if (actionType != null && !actionType.trim().isEmpty()) {
            tags.add(actionType.trim().toLowerCase(Locale.ROOT));
        }

        for (TaskMemoEntry existing : entries) {
            boolean sameAction = safeEq(existing.getActionType(), actionType);
            boolean sameAlgo = safeEq(existing.getRecommendedAlgorithm(), recommendedAlgorithm);
            boolean samePreset = safeEq(existing.getPreset(), preset);
            boolean highOverlap = jaccardSimilarity(existing.getFeatureTags(), tags) >= 0.85;
            if (sameAction && sameAlgo && samePreset && highOverlap) {
                existing.setSummary(summary);
                existing.setToolSequence(toolSequence);
                existing.incrementHitCount(now);
                saveQuietly();
                return existing;
            }
        }

        TaskMemoEntry created = new TaskMemoEntry(
                UUID.randomUUID().toString(),
                intent == null ? "" : intent.trim(),
                actionType == null ? "general" : actionType.trim(),
                tags,
                preset,
                recommendedAlgorithm,
                toolSequence,
                summary == null ? "" : summary.trim(),
                1,
                now,
                now
        );
        entries.add(created);
        saveQuietly();
        return created;
    }

    /**
     * Finds stored memo entries whose normalized feature tags achieve Jaccard similarity
     * {@code >= threshold} with the query, sorted descending by similarity then hit count.
     *
     * @param query     natural-language task query
     * @param threshold minimum Jaccard similarity in {@code [0.0, 1.0]}
     * @return sorted list of {@link MemoMatch}
     */
    public synchronized List<MemoMatch> findSimilar(String query, double threshold) {
        Set<String> queryTags = extractFeatureTags(query);
        if (queryTags.isEmpty() || entries.isEmpty()) {
            return Collections.emptyList();
        }
        List<MemoMatch> matches = new ArrayList<>();
        String normalizedQuery = normalizeText(query);
        for (TaskMemoEntry entry : entries) {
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
        return matches;
    }

    /**
     * Finds the highest-similarity memo entry meeting {@code threshold}, increments its hit count,
     * persists the updated counter to disk, and returns the match.
     *
     * @param query     natural-language task query
     * @param threshold minimum Jaccard similarity in {@code [0.0, 1.0]}
     * @return optional best {@link MemoMatch}
     */
    public synchronized Optional<MemoMatch> recallBest(String query, double threshold) {
        List<MemoMatch> matches = findSimilar(query, threshold);
        if (matches.isEmpty()) {
            return Optional.empty();
        }
        MemoMatch best = matches.get(0);
        best.getEntry().incrementHitCount(System.currentTimeMillis());
        saveQuietly();
        return Optional.of(best);
    }

    public synchronized List<TaskMemoEntry> listAll() {
        return Collections.unmodifiableList(new ArrayList<>(entries));
    }

    public synchronized int size() {
        return entries.size();
    }

    /**
     * Extracts normalized bilingual (EN + CN) domain and lexical feature tags from a query.
     *
     * @param text raw user prompt or intent
     * @return ordered set of normalized lowercase feature tags
     */
    public static Set<String> extractFeatureTags(String text) {
        if (text == null || text.trim().isEmpty()) {
            return Collections.emptySet();
        }
        String lower = text.toLowerCase(Locale.ROOT);
        Set<String> tags = new LinkedHashSet<>();

        // Canonical domain synonym tags (bridges Chinese & English phrasings)
        for (Map.Entry<String, List<String>> synonym : DOMAIN_SYNONYMS.entrySet()) {
            for (String keyword : synonym.getValue()) {
                if (lower.contains(keyword)) {
                    tags.add(synonym.getKey());
                    break;
                }
            }
        }

        // ASCII alphanumeric tokens (filtering short stop words)
        String[] parts = lower.split("[^a-z0-9_\\-]+");
        for (String token : parts) {
            if (token.length() >= 2 && !STOP_WORDS.contains(token)) {
                tags.add(token);
            }
        }

        return tags;
    }

    /**
     * Computes Jaccard similarity {@code |A intersect B| / |A union B|}.
     *
     * @param a first tag set
     * @param b second tag set
     * @return similarity in {@code [0.0, 1.0]}
     */
    public static double jaccardSimilarity(Set<String> a, Set<String> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
            return 0.0;
        }
        int intersection = 0;
        for (String item : a) {
            if (b.contains(item)) {
                intersection++;
            }
        }
        int union = a.size() + b.size() - intersection;
        return union == 0 ? 0.0 : ((double) intersection / (double) union);
    }

    private void saveQuietly() {
        try {
            save();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to persist TaskMemoStore to " + memoFile + ": " + e.getMessage(), e);
        }
    }

    private static String normalizeText(String text) {
        if (text == null) {
            return "";
        }
        return text.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static boolean safeEq(String a, String b) {
        if (a == null) {
            return b == null;
        }
        return a.equalsIgnoreCase(b);
    }

    private static Map<String, List<String>> buildDomainSynonyms() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("dag", Arrays.asList("dag", "depend", "workflow", "precedence", "compactdag", "依赖", "工作流", "任务图", "前置"));
        map.put("multi-skill", Arrays.asList("multi-skill", "multiskill", "skill", "onlinemultiskill", "team", "技能", "多技能", "协作团队"));
        map.put("robust", Arrays.asList("robust", "dropout", "reliab", "backup", "redundant", "robustta", "鲁棒", "爽约", "可靠", "冗余", "容错"));
        map.put("auction", Arrays.asList("auction", "privacy", "truthful", "incentive", "differential", "bid", "privacytruthfulauction", "拍卖", "隐私", "激励", "真实性", "差分隐私", "报价"));
        map.put("spatiotemporal", Arrays.asList("spatiotemporal", "correlat", "stcorrelatedmta", "budget", "hotspot", "cluster", "时空", "相关", "预算", "热点"));
        map.put("trajectory", Arrays.asList("trajectory", "opportunistic", "detour", "taskme", "fpmt", "mpmt", "轨迹", "顺路", "绕路", "主动移动"));
        map.put("benchmark", Arrays.asList("benchmark", "compare", "comparison", "experiment", "eval", "基准", "对比", "评测", "仿真", "实验"));
        map.put("generate", Arrays.asList("generate", "scenario", "synthetic", "preset", "生成", "场景", "合成"));
        map.put("quality", Arrays.asList("quality", "truth-discovery", "truth", "majority", "outlier", "tro", "质量", "真值", "异常", "投票"));
        map.put("scaffold", Arrays.asList("scaffold", "plugin", "spi", "template", "脚手架", "插件", "模板"));
        map.put("list", Arrays.asList("list", "catalog", "papers", "列出", "算法列表", "论文列表", "有哪些算法"));
        map.put("recommend", Arrays.asList("recommend", "suggest", "choose", "which algorithm", "推荐", "选什么算法", "用什么算法", "适合"));
        map.put("algorithm", Arrays.asList("algorithm", "algo", "算法"));
        map.put("worker", Arrays.asList("worker", "participant", "工人", "参与者"));
        map.put("assign", Arrays.asList("assign", "schedule", "allocation", "分配", "调度", "派单"));
        return Collections.unmodifiableMap(map);
    }
}
