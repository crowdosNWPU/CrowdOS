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
package cn.crowdos.aaas.registry;

import cn.crowdos.aaas.algorithms.CCS_TAProvider;
import cn.crowdos.aaas.algorithms.CompactDAGProvider;
import cn.crowdos.aaas.algorithms.HeteroCollabProvider;
import cn.crowdos.aaas.algorithms.ICrowdProvider;
import cn.crowdos.aaas.algorithms.OnlineMultiSkillProvider;
import cn.crowdos.aaas.algorithms.PrivacyTruthfulAuctionProvider;
import cn.crowdos.aaas.algorithms.RobustTAProvider;
import cn.crowdos.aaas.algorithms.STCorrelatedMTAProvider;
import cn.crowdos.aaas.algorithms.StackelbergIncentiveProvider;
import cn.crowdos.aaas.algorithms.TaskMeProvider;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Catalog summarizing all built-in and SPI/dynamically registered scheduling algorithms
 * along with their {@link AlgorithmMetadata} (including {@code @PaperReference} citations)
 * and supported constraint types from an initialized {@link CrowdKernel}.
 */
public class AlgorithmCatalog {

    private static final Set<String> BUILT_IN_NAMES = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList("DefaultAlgo", "PTMost", "T_Most", "T_Random", "GGA_I")
    ));

    private static final Map<String, List<String>> KNOWN_SUPPORTED_CONSTRAINTS;

    static {
        Map<String, List<String>> map = new HashMap<>();
        map.put("DefaultAlgo", Collections.singletonList("Any Constraint"));
        map.put("PTMost", Collections.singletonList("POIConstraint"));
        map.put("T_Most", Collections.singletonList("POIConstraint"));
        map.put("T_Random", Collections.singletonList("POIConstraint"));
        map.put("GGA_I", Collections.singletonList("POIConstraint"));
        map.put(STCorrelatedMTAProvider.ALGO_NAME, Collections.unmodifiableList(
                Arrays.asList("POIConstraint", "BudgetConstraint", "SkillSetConstraint", "ReliabilityThresholdConstraint")
        ));
        map.put(CompactDAGProvider.ALGO_NAME, Collections.unmodifiableList(
                Arrays.asList("DependenceConstraint", "POIConstraint", "BudgetConstraint")
        ));
        map.put(OnlineMultiSkillProvider.ALGO_NAME, Collections.unmodifiableList(
                Arrays.asList("SkillSetConstraint", "BudgetConstraint", "POIConstraint")
        ));
        map.put(RobustTAProvider.ALGO_NAME, Collections.unmodifiableList(
                Arrays.asList("ReliabilityThresholdConstraint", "POIConstraint", "BudgetConstraint")
        ));
        map.put(TaskMeProvider.ALGO_NAME, Collections.unmodifiableList(
                Arrays.asList("POIConstraint", "BudgetConstraint", "ReliabilityThresholdConstraint")
        ));
        map.put(PrivacyTruthfulAuctionProvider.ALGO_NAME, Collections.unmodifiableList(
                Arrays.asList("PrivacyLocationConstraint", "POIConstraint", "BudgetConstraint", "ReliabilityThresholdConstraint")
        ));
        map.put(StackelbergIncentiveProvider.ALGO_NAME, Collections.unmodifiableList(
                Arrays.asList("BudgetConstraint", "POIConstraint", "PrivacyLocationConstraint", "ReliabilityThresholdConstraint", "HeterogeneousNodeConstraint")
        ));
        map.put(HeteroCollabProvider.ALGO_NAME, Collections.unmodifiableList(
                Arrays.asList("HeterogeneousNodeConstraint", "POIConstraint", "SkillSetConstraint", "ReliabilityThresholdConstraint", "BudgetConstraint")
        ));
        map.put(CCS_TAProvider.ALGO_NAME, Collections.unmodifiableList(
                Arrays.asList("POIConstraint", "BudgetConstraint", "SkillSetConstraint", "ReliabilityThresholdConstraint")
        ));
        map.put(ICrowdProvider.ALGO_NAME, Collections.unmodifiableList(
                Arrays.asList("POIConstraint", "BudgetConstraint", "SkillSetConstraint", "ReliabilityThresholdConstraint")
        ));
        KNOWN_SUPPORTED_CONSTRAINTS = Collections.unmodifiableMap(map);
    }

    /**
     * Immutable catalog entry describing a single registered CrowdOS algorithm.
     */
    public static final class AlgorithmEntry {
        private final String name;
        private final boolean builtIn;
        private final boolean active;
        private final boolean hasPaperReference;
        private final String paperTitle;
        private final String authors;
        private final String venue;
        private final int year;
        private final String category;
        private final String summary;
        private final List<String> supportedConstraints;

        public AlgorithmEntry(
                AlgorithmMetadata metadata,
                boolean builtIn,
                boolean active,
                List<String> supportedConstraints) {
            this.name = metadata.getName();
            this.builtIn = builtIn;
            this.active = active;
            this.hasPaperReference = metadata.hasPaperReference();
            this.paperTitle = metadata.getPaperTitle();
            this.authors = metadata.getAuthors();
            this.venue = metadata.getVenue();
            this.year = metadata.getYear();
            this.category = metadata.getCategory();
            this.summary = metadata.getSummary();
            this.supportedConstraints = supportedConstraints == null
                    ? Collections.<String>emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(supportedConstraints));
        }

        public String getName() {
            return name;
        }

        public boolean isBuiltIn() {
            return builtIn;
        }

        public boolean isActive() {
            return active;
        }

        public boolean isHasPaperReference() {
            return hasPaperReference;
        }

        public boolean hasPaperReference() {
            return hasPaperReference;
        }

        public String getPaperTitle() {
            return paperTitle;
        }

        public String getAuthors() {
            return authors;
        }

        public String getVenue() {
            return venue;
        }

        public int getYear() {
            return year;
        }

        public String getCategory() {
            return category;
        }

        public String getSummary() {
            return summary;
        }

        public List<String> getSupportedConstraints() {
            return supportedConstraints;
        }
    }

    private final Map<String, AlgorithmEntry> entries;
    private final String activeAlgorithm;

    /**
     * Builds an {@link AlgorithmCatalog} snapshot from an initialized {@link CrowdKernel}.
     *
     * @param kernel initialized CrowdKernel instance
     */
    public AlgorithmCatalog(CrowdKernel kernel) {
        if (kernel == null) {
            throw new IllegalArgumentException("CrowdKernel must not be null");
        }
        this.activeAlgorithm = kernel.getActiveAlgorithm();
        Map<String, AlgorithmMetadata> metadataMap = kernel.getAllAlgorithmMetadata();
        Map<String, AlgorithmEntry> built = new LinkedHashMap<>();
        for (Map.Entry<String, AlgorithmMetadata> entry : metadataMap.entrySet()) {
            String name = entry.getKey();
            AlgorithmMetadata metadata = entry.getValue();
            boolean isBuiltIn = BUILT_IN_NAMES.contains(name);
            boolean isActive = name.equals(activeAlgorithm);
            List<String> constraints = KNOWN_SUPPORTED_CONSTRAINTS.containsKey(name)
                    ? KNOWN_SUPPORTED_CONSTRAINTS.get(name)
                    : Collections.<String>emptyList();
            built.put(name, new AlgorithmEntry(metadata, isBuiltIn, isActive, constraints));
        }
        this.entries = Collections.unmodifiableMap(built);
    }

    /**
     * Static factory creating an {@link AlgorithmCatalog} from an initialized {@link CrowdKernel}.
     *
     * @param kernel initialized CrowdKernel instance
     * @return algorithm catalog snapshot
     */
    public static AlgorithmCatalog fromKernel(CrowdKernel kernel) {
        return new AlgorithmCatalog(kernel);
    }

    public List<AlgorithmEntry> listAll() {
        return Collections.unmodifiableList(new ArrayList<>(entries.values()));
    }

    public List<AlgorithmEntry> listPaperAlgorithms() {
        List<AlgorithmEntry> result = new ArrayList<>();
        for (AlgorithmEntry entry : entries.values()) {
            if (entry.hasPaperReference()) {
                result.add(entry);
            }
        }
        return Collections.unmodifiableList(result);
    }

    public List<AlgorithmEntry> listBuiltInAlgorithms() {
        List<AlgorithmEntry> result = new ArrayList<>();
        for (AlgorithmEntry entry : entries.values()) {
            if (entry.isBuiltIn()) {
                result.add(entry);
            }
        }
        return Collections.unmodifiableList(result);
    }

    public List<AlgorithmEntry> listSpiAlgorithms() {
        List<AlgorithmEntry> result = new ArrayList<>();
        for (AlgorithmEntry entry : entries.values()) {
            if (!entry.isBuiltIn()) {
                result.add(entry);
            }
        }
        return Collections.unmodifiableList(result);
    }

    public AlgorithmEntry get(String name) {
        if (name == null) {
            return null;
        }
        return entries.get(name.trim());
    }

    public boolean contains(String name) {
        return get(name) != null;
    }

    public int size() {
        return entries.size();
    }

    public String getActiveAlgorithm() {
        return activeAlgorithm;
    }

    public List<AlgorithmEntry> findByVenue(String venueQuery) {
        if (venueQuery == null || venueQuery.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String needle = venueQuery.trim().toLowerCase(Locale.ROOT);
        List<AlgorithmEntry> result = new ArrayList<>();
        for (AlgorithmEntry entry : entries.values()) {
            if (entry.getVenue().toLowerCase(Locale.ROOT).contains(needle)) {
                result.add(entry);
            }
        }
        return Collections.unmodifiableList(result);
    }

    public List<AlgorithmEntry> findByCategory(String categoryQuery) {
        if (categoryQuery == null || categoryQuery.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String needle = categoryQuery.trim().toLowerCase(Locale.ROOT);
        List<AlgorithmEntry> result = new ArrayList<>();
        for (AlgorithmEntry entry : entries.values()) {
            if (entry.getCategory().toLowerCase(Locale.ROOT).contains(needle)) {
                result.add(entry);
            }
        }
        return Collections.unmodifiableList(result);
    }

    public List<AlgorithmEntry> findByConstraint(String constraintName) {
        if (constraintName == null || constraintName.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String needle = constraintName.trim().toLowerCase(Locale.ROOT);
        List<AlgorithmEntry> result = new ArrayList<>();
        for (AlgorithmEntry entry : entries.values()) {
            for (String c : entry.getSupportedConstraints()) {
                if (c.toLowerCase(Locale.ROOT).contains(needle)) {
                    result.add(entry);
                    break;
                }
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Formats the catalog as a Markdown summary table.
     *
     * @return Markdown table representation
     */
    public String formatMarkdownTable() {
        StringBuilder sb = new StringBuilder();
        sb.append("| Algorithm | Source | Venue | Year | Category | Paper Title |\n");
        sb.append("|---|---|---|---|---|---|\n");
        for (AlgorithmEntry entry : entries.values()) {
            sb.append("| ").append(entry.getName())
                    .append(" | ").append(entry.isBuiltIn() ? "Built-in" : "SPI")
                    .append(" | ").append(entry.getVenue().isEmpty() ? "-" : entry.getVenue())
                    .append(" | ").append(entry.getYear() > 0 ? entry.getYear() : "-")
                    .append(" | ").append(entry.getCategory().isEmpty() ? "-" : entry.getCategory())
                    .append(" | ").append(entry.getPaperTitle().isEmpty() ? "-" : entry.getPaperTitle())
                    .append(" |\n");
        }
        return sb.toString();
    }
}
