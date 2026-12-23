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
package cn.crowdos.server.service;

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.aaas.registry.AlgorithmCatalog.AlgorithmEntry;
import cn.crowdos.server.model.BenchmarkRunRequest;
import cn.crowdos.server.model.CitedPaperInfo;
import cn.crowdos.server.model.ExperimentAnalysisRequest;
import cn.crowdos.server.model.ExperimentAnalysisResponse;
import cn.crowdos.server.model.IncentiveEvaluateRequest;
import cn.crowdos.server.model.PrivacyConfigResponse;
import cn.crowdos.server.model.PrivacyTradeoffRequest;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.simsys.export.LatexReportExporter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic statistical analysis and publication drafting engine for CrowdOS 2.0 experiments
 * ({@code BENCHMARK}, {@code SWEEP}, {@code INCENTIVE}, {@code PRIVACY_TRADEOFF}, {@code LIVE_SNAPSHOT}).
 *
 * <p>All numeric conclusions are computed deterministically from experimental payloads or live state.
 * Citations in {@code citedPapers} and {@code latexDiscussionSnippet} are strictly sourced from
 * verified {@code @PaperReference} metadata in {@link AlgorithmCatalog} using cite keys identical
 * to {@link cn.crowdos.simsys.export.BibTexExporter} (zero fabricated citations). When an OpenAI-compatible
 * endpoint is configured, an optional constrained polishing pass may refine prose while strictly
 * verifying citation integrity and falling back seamlessly to deterministic output on any error.</p>
 */
public class ExperimentAnalysisEngine {

    public static final String SOURCE_BENCHMARK = "BENCHMARK";
    public static final String SOURCE_SWEEP = "SWEEP";
    public static final String SOURCE_INCENTIVE = "INCENTIVE";
    public static final String SOURCE_PRIVACY_TRADEOFF = "PRIVACY_TRADEOFF";
    public static final String SOURCE_LIVE_SNAPSHOT = "LIVE_SNAPSHOT";

    private static final Logger LOGGER = LoggerFactory.getLogger(ExperimentAnalysisEngine.class);
    private static final int LLM_CONNECT_TIMEOUT_MS = 10_000;
    private static final int LLM_READ_TIMEOUT_MS = 30_000;
    private static final Pattern LATEX_CITE_PATTERN = Pattern.compile("\\\\cite\\{([^}]*)\\}");

    private static final Set<String> VALID_SOURCES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            SOURCE_BENCHMARK, SOURCE_SWEEP, SOURCE_INCENTIVE, SOURCE_PRIVACY_TRADEOFF, SOURCE_LIVE_SNAPSHOT
    )));

    private final LiveCrowdService liveCrowdService;
    private final AlgorithmCatalog algorithmCatalog;
    private final String defaultApiKey;
    private final String defaultBaseUrl;
    private final String defaultModel;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ExperimentAnalysisEngine(
            LiveCrowdService liveCrowdService,
            AlgorithmCatalog algorithmCatalog,
            String defaultApiKey,
            String defaultBaseUrl,
            String defaultModel) {
        this.liveCrowdService = liveCrowdService;
        this.algorithmCatalog = algorithmCatalog;
        this.defaultApiKey = defaultApiKey == null ? "" : defaultApiKey.trim();
        this.defaultBaseUrl = (defaultBaseUrl == null || defaultBaseUrl.trim().isEmpty())
                ? AgentChatServiceImpl.DEFAULT_LLM_BASE_URL
                : defaultBaseUrl.trim();
        this.defaultModel = (defaultModel == null || defaultModel.trim().isEmpty())
                ? AgentChatServiceImpl.DEFAULT_LLM_MODEL
                : defaultModel.trim();
    }

    /**
     * Analyzes an experiment payload (or current live system state) and produces publication-ready
     * CN/EN conclusions, LaTeX discussion snippet, Markdown report, grounded metrics, and verified citations.
     *
     * @param request analysis request (may be {@code null}, defaulting to {@code LIVE_SNAPSHOT} in {@code zh})
     * @return structured analysis response
     */
    public ExperimentAnalysisResponse analyze(ExperimentAnalysisRequest request) {
        return analyze(request, true);
    }

    /**
     * Analyzes an experiment payload with explicit control over whether optional LLM polishing is allowed.
     *
     * @param request        analysis request
     * @param allowLlmPolish whether to attempt LLM prose polishing when credentials are available
     * @return structured analysis response
     */
    public ExperimentAnalysisResponse analyze(ExperimentAnalysisRequest request, boolean allowLlmPolish) {
        ExperimentAnalysisRequest req = request != null ? request : new ExperimentAnalysisRequest();
        String lang = normalizeLanguage(req.getLanguage());
        String sourceType = resolveSourceType(req.getSourceType(), req.getPayload());

        ExperimentAnalysisResponse response;
        if (SOURCE_BENCHMARK.equals(sourceType)) {
            response = analyzeBenchmark(req, lang);
        } else if (SOURCE_SWEEP.equals(sourceType)) {
            response = analyzeSweep(req, lang);
        } else if (SOURCE_INCENTIVE.equals(sourceType)) {
            response = analyzeIncentive(req, lang);
        } else if (SOURCE_PRIVACY_TRADEOFF.equals(sourceType)) {
            response = analyzePrivacyTradeoff(req, lang);
        } else {
            response = analyzeLiveSnapshot(req, lang);
        }

        response.setSourceType(sourceType);
        response.setLanguage(lang);
        response.setUsedLlm(false);

        if (allowLlmPolish) {
            String effectiveApiKey = firstNonBlank(req.getApiKey(), defaultApiKey);
            if (!effectiveApiKey.isEmpty()) {
                String effectiveBaseUrl = firstNonBlank(req.getBaseUrl(), defaultBaseUrl);
                String effectiveModel = firstNonBlank(req.getModel(), defaultModel);
                tryPolishWithLlm(response, effectiveApiKey, effectiveBaseUrl, effectiveModel);
            }
        }

        return response;
    }

    /**
     * Resolves verified {@link CitedPaperInfo} entries strictly from runtime {@code @PaperReference}
     * annotations in {@link AlgorithmCatalog}, using the exact cite-key derivation rule of
     * {@link cn.crowdos.simsys.export.BibTexExporter}.
     */
    public List<CitedPaperInfo> resolveVerifiedCitations(Collection<String> algorithmNames) {
        if (algorithmCatalog == null || algorithmNames == null || algorithmNames.isEmpty()) {
            return new ArrayList<>();
        }
        Set<String> targetNames = new LinkedHashSet<>();
        for (String name : algorithmNames) {
            if (name != null && !name.trim().isEmpty()) {
                targetNames.add(name.trim());
            }
        }
        Set<String> emittedKeys = new LinkedHashSet<>();
        emittedKeys.add("crowdos_nwpu");

        List<CitedPaperInfo> cited = new ArrayList<>();
        for (String name : targetNames) {
            AlgorithmEntry entry = algorithmCatalog.get(name);
            if (entry == null || !entry.hasPaperReference()) {
                continue;
            }
            String title = safeTrim(entry.getPaperTitle());
            String authors = safeTrim(entry.getAuthors());
            String venue = safeTrim(entry.getVenue());
            if (title.isEmpty() || authors.isEmpty() || venue.isEmpty()) {
                continue;
            }
            String citeKey = buildUniqueCiteKey(entry, emittedKeys);
            cited.add(new CitedPaperInfo(
                    entry.getName(),
                    citeKey,
                    title,
                    authors,
                    venue,
                    entry.getYear()
            ));
        }
        return cited;
    }

    // -------------------------------------------------------------------------
    // 1. BENCHMARK Analysis
    // -------------------------------------------------------------------------

    private ExperimentAnalysisResponse analyzeBenchmark(ExperimentAnalysisRequest req, String lang) {
        JsonNode root = toJsonNode(req.getPayload());
        if (isEmptyNode(root) || (!hasNonEmptyArray(root, "aggregatedResults") && !hasNonEmptyArray(root, "results"))) {
            if (liveCrowdService != null) {
                BenchmarkRunRequest benchReq = new BenchmarkRunRequest();
                benchReq.setPreset("CAMPUS_MCS");
                benchReq.setSeed(Long.valueOf(42L));
                benchReq.setEnableReliability(Boolean.TRUE);
                root = objectMapper.valueToTree(liveCrowdService.runBenchmark(benchReq));
            } else {
                throw new IllegalArgumentException(
                        "BENCHMARK analysis requires non-empty 'results' or 'aggregatedResults' in payload"
                );
            }
        }

        String scenarioName = textOr(root, "scenarioName", "CrowdOS Benchmark");
        int seedCount = 1;
        JsonNode seedsNode = root.get("seeds");
        if (seedsNode != null && seedsNode.isArray() && seedsNode.size() > 0) {
            seedCount = seedsNode.size();
        }

        List<BenchmarkAlgoStat> stats = parseBenchmarkStats(root, seedCount);
        if (stats.isEmpty()) {
            throw new IllegalArgumentException("BENCHMARK payload contains no recognizable algorithm records");
        }
        if (stats.get(0).seedCount > seedCount) {
            seedCount = stats.get(0).seedCount;
        }
        boolean multiSeed = hasNonEmptyArray(root, "aggregatedResults") || seedCount > 1;

        final String focusMetric = normalizeFocusMetric(req.getFocusMetric(), "completionRate");
        final boolean focusHigherBetter = isHigherBetter(focusMetric);

        List<BenchmarkAlgoStat> ranked = new ArrayList<>(stats);
        Collections.sort(ranked, new Comparator<BenchmarkAlgoStat>() {
            @Override
            public int compare(BenchmarkAlgoStat a, BenchmarkAlgoStat b) {
                Double va = a.metricMean(focusMetric);
                Double vb = b.metricMean(focusMetric);
                if (va != null && vb != null && Math.abs(va.doubleValue() - vb.doubleValue()) > 1e-9) {
                    return focusHigherBetter
                            ? Double.compare(vb.doubleValue(), va.doubleValue())
                            : Double.compare(va.doubleValue(), vb.doubleValue());
                }
                if (va == null && vb != null) {
                    return 1;
                }
                if (va != null && vb == null) {
                    return -1;
                }
                int cmpComp = Double.compare(b.completionRate, a.completionRate);
                if (cmpComp != 0) {
                    return cmpComp;
                }
                return Double.compare(a.totalTravelDistance, b.totalTravelDistance);
            }
        });

        BenchmarkAlgoStat top = ranked.get(0);
        BenchmarkAlgoStat baseline = selectBaseline(ranked);

        // Best per core metric
        BenchmarkAlgoStat bestComp = bestByMetric(stats, "completionRate", true);
        BenchmarkAlgoStat bestDist = bestByMetric(stats, "totalTravelDistance", false);
        BenchmarkAlgoStat bestCost = bestByMetric(stats, "totalCost", false);
        BenchmarkAlgoStat bestGini = bestByMetric(stats, "workloadGini", false);
        BenchmarkAlgoStat bestMae = bestByMetric(stats, "truthMae", false);
        BenchmarkAlgoStat bestRuntime = bestByMetric(stats, "runtimeMillis", false);

        double compDeltaPp = (top.completionRate - baseline.completionRate) * 100.0;
        double distDelta = baseline.totalTravelDistance - top.totalTravelDistance;
        double distReductionPct = baseline.totalTravelDistance > 1e-9
                ? (distDelta / baseline.totalTravelDistance) * 100.0
                : 0.0;
        double costDelta = top.totalCost - baseline.totalCost;
        double costChangePct = baseline.totalCost > 1e-9 ? (costDelta / baseline.totalCost) * 100.0 : 0.0;
        double giniDelta = top.workloadGini - baseline.workloadGini;
        Double maeDelta = (top.truthMae != null && baseline.truthMae != null)
                ? Double.valueOf(top.truthMae.doubleValue() - baseline.truthMae.doubleValue())
                : null;

        List<String> allAlgoNames = new ArrayList<>();
        for (BenchmarkAlgoStat s : ranked) {
            allAlgoNames.add(s.algorithmName);
        }
        List<CitedPaperInfo> citedPapers = resolveVerifiedCitations(allAlgoNames);
        Map<String, String> citeKeyByAlgo = mapCiteKeys(citedPapers);

        boolean zh = "zh".equals(lang);
        String title = nonBlankOr(req.getTitle(), zh
                ? ("多算法基准评测实验分析：" + scenarioName)
                : ("Multi-Algorithm Benchmark Analysis: " + scenarioName));

        String topCompText = formatPercentMeanStd(top.completionRate, top.completionRateStd, multiSeed);
        String baseCompText = formatPercentMeanStd(baseline.completionRate, baseline.completionRateStd, multiSeed);
        String topDistText = formatScalarMeanStd(top.totalTravelDistance, top.totalTravelDistanceStd, multiSeed, 2);
        String baseDistText = formatScalarMeanStd(baseline.totalTravelDistance, baseline.totalTravelDistanceStd, multiSeed, 2);
        String topCostText = formatScalarMeanStd(top.totalCost, top.totalCostStd, multiSeed, 2);
        String topGiniText = formatScalarMeanStd(top.workloadGini, top.workloadGiniStd, multiSeed, 4);
        String topRuntimeText = formatScalarMeanStd(top.runtimeMillis, top.runtimeMillisStd, multiSeed, 2);

        String executiveSummary;
        List<String> findings = new ArrayList<>();
        String latex;

        if (zh) {
            executiveSummary = String.format(
                    Locale.US,
                    "在 %s 场景（共评测 %d 种算法%s）上，以 %s 为核心指标排序，%s 综合表现最优：任务完成率达 %s，总移动距离为 %s，总成本为 %s，负载基尼系数为 %s。",
                    scenarioName,
                    stats.size(),
                    multiSeed ? ("，" + seedCount + " 组随机种子均值±标准差") : "",
                    metricLabelZh(focusMetric),
                    top.algorithmName,
                    topCompText,
                    topDistText,
                    topCostText,
                    topGiniText
            );

            if (!top.algorithmName.equals(baseline.algorithmName)) {
                findings.add(String.format(
                        Locale.US,
                        "对比基线 %s（完成率 %s，总距离 %s），%s 将任务完成率变化 %+.2f 个百分点，并将总移动距离%s %.2f（%.1f%%），总成本变化 %+.2f（%+.1f%%）。",
                        baseline.algorithmName, baseCompText, baseDistText,
                        top.algorithmName, compDeltaPp,
                        distDelta >= 0.0 ? "降低" : "增加", Math.abs(distDelta), Math.abs(distReductionPct),
                        costDelta, costChangePct
                ));
            } else {
                findings.add(String.format(
                        Locale.US,
                        "单一算法评测：%s 达成 %s 任务完成率、%s 总移动距离与 %s ms 计算耗时。",
                        top.algorithmName, topCompText, topDistText, topRuntimeText
                ));
            }

            findings.add(String.format(
                    Locale.US,
                    "单项最优分布：完成率最高为 %s（%s），移动距离最短为 %s（%s），成本最低为 %s（%s）。",
                    bestComp.algorithmName, formatPercentMeanStd(bestComp.completionRate, bestComp.completionRateStd, multiSeed),
                    bestDist.algorithmName, formatScalarMeanStd(bestDist.totalTravelDistance, bestDist.totalTravelDistanceStd, multiSeed, 2),
                    bestCost.algorithmName, formatScalarMeanStd(bestCost.totalCost, bestCost.totalCostStd, multiSeed, 2)
            ));

            findings.add(String.format(
                    Locale.US,
                    "公平性与计算效率：%s 获得最低负载基尼系数（%s），%s 计算速度最快（%s ms）。",
                    bestGini.algorithmName, formatScalarMeanStd(bestGini.workloadGini, bestGini.workloadGiniStd, multiSeed, 4),
                    bestRuntime.algorithmName, formatScalarMeanStd(bestRuntime.runtimeMillis, bestRuntime.runtimeMillisStd, multiSeed, 2)
            ));

            if (bestMae != null && bestMae.truthMae != null) {
                findings.add(String.format(
                        Locale.US,
                        "TRO 真值发现精度：在含噪观测下，%s 取得最低真值平均绝对误差（MAE = %s）。",
                        bestMae.algorithmName, formatScalarMeanStd(bestMae.truthMae.doubleValue(), bestMae.truthMaeStd, multiSeed, 4)
                ));
            }

            if (ranked.size() >= 3) {
                findings.add(String.format(
                        Locale.US,
                        "按 %s 排序前三名依次为：%s > %s > %s。",
                        metricLabelZh(focusMetric),
                        ranked.get(0).algorithmName,
                        ranked.get(1).algorithmName,
                        ranked.get(2).algorithmName
                ));
            }

            StringBuilder ltx = new StringBuilder();
            ltx.append("在 ").append(LatexReportExporter.escapeLatex(scenarioName))
                    .append(" 实验场景中（共评估 ").append(stats.size()).append(" 种调度算法");
            if (multiSeed) {
                ltx.append("，基于 ").append(seedCount).append(" 组随机种子统计均值$\\pm$标准差");
            }
            ltx.append("），").append(formatLatexAlgo(top.algorithmName, citeKeyByAlgo))
                    .append(" 在").append(metricLabelZh(focusMetric)).append("指标上取得最优综合性能，实现 ")
                    .append(formatLatexPercentMeanStd(top.completionRate, top.completionRateStd, multiSeed))
                    .append(" 的任务完成率、")
                    .append(formatLatexScalarMeanStd(top.totalTravelDistance, top.totalTravelDistanceStd, multiSeed, 2))
                    .append(" 的总移动距离、")
                    .append(formatLatexScalarMeanStd(top.totalCost, top.totalCostStd, multiSeed, 2))
                    .append(" 的总任务成本以及 ")
                    .append(formatLatexScalarMeanStd(top.workloadGini, top.workloadGiniStd, multiSeed, 4))
                    .append(" 的负载基尼系数。");
            if (!top.algorithmName.equals(baseline.algorithmName)) {
                ltx.append("相较于基线方法 ").append(formatLatexAlgo(baseline.algorithmName, citeKeyByAlgo))
                        .append("（完成率 ")
                        .append(formatLatexPercentMeanStd(baseline.completionRate, baseline.completionRateStd, multiSeed))
                        .append("，移动距离 ")
                        .append(formatLatexScalarMeanStd(baseline.totalTravelDistance, baseline.totalTravelDistanceStd, multiSeed, 2))
                        .append("），").append(LatexReportExporter.escapeLatex(top.algorithmName))
                        .append(String.format(Locale.US, " 将完成率变化 %+.2f 个百分点，并将总移动距离%s %.1f\\%%。",
                                compDeltaPp, distDelta >= 0.0 ? "降低" : "增加", Math.abs(distReductionPct)));
            }
            if (bestMae != null && bestMae.truthMae != null) {
                ltx.append("在真值发现鲁棒性方面，").append(formatLatexAlgo(bestMae.algorithmName, citeKeyByAlgo))
                        .append(" 取得最低的真值估计误差（MAE 为 ")
                        .append(formatLatexScalarMeanStd(bestMae.truthMae.doubleValue(), bestMae.truthMaeStd, multiSeed, 4))
                        .append("）。");
            }
            appendAdditionalVerifiedMentionsZh(ltx, ranked, top.algorithmName, baseline.algorithmName,
                    bestMae == null ? null : bestMae.algorithmName, citeKeyByAlgo);
            latex = ltx.toString();
        } else {
            executiveSummary = String.format(
                    Locale.US,
                    "On the %s benchmark (%d algorithms%s), %s ranks first under %s with %s completion rate, %s total travel distance, %s total cost, and %s workload Gini.",
                    scenarioName,
                    stats.size(),
                    multiSeed ? (", " + seedCount + " seeds Mean ± Std") : "",
                    top.algorithmName,
                    metricLabelEn(focusMetric),
                    topCompText,
                    topDistText,
                    topCostText,
                    topGiniText
            );

            if (!top.algorithmName.equals(baseline.algorithmName)) {
                findings.add(String.format(
                        Locale.US,
                        "Compared against baseline %s (%s completion, %s travel distance), %s shifts completion rate by %+.2f percentage points, %s travel distance by %.2f (%.1f%%), and changes total cost by %+.2f (%+.1f%%).",
                        baseline.algorithmName, baseCompText, baseDistText,
                        top.algorithmName, compDeltaPp,
                        distDelta >= 0.0 ? "reduces" : "increases", Math.abs(distDelta), Math.abs(distReductionPct),
                        costDelta, costChangePct
                ));
            } else {
                findings.add(String.format(
                        Locale.US,
                        "Single-algorithm run: %s achieved %s completion rate, %s travel distance, and %s ms runtime.",
                        top.algorithmName, topCompText, topDistText, topRuntimeText
                ));
            }

            findings.add(String.format(
                    Locale.US,
                    "Per-metric leaders: highest completion rate is %s (%s), shortest travel distance is %s (%s), and lowest cost is %s (%s).",
                    bestComp.algorithmName, formatPercentMeanStd(bestComp.completionRate, bestComp.completionRateStd, multiSeed),
                    bestDist.algorithmName, formatScalarMeanStd(bestDist.totalTravelDistance, bestDist.totalTravelDistanceStd, multiSeed, 2),
                    bestCost.algorithmName, formatScalarMeanStd(bestCost.totalCost, bestCost.totalCostStd, multiSeed, 2)
            ));

            findings.add(String.format(
                    Locale.US,
                    "Fairness and latency: %s achieves the lowest workload Gini (%s), while %s achieves the fastest runtime (%s ms).",
                    bestGini.algorithmName, formatScalarMeanStd(bestGini.workloadGini, bestGini.workloadGiniStd, multiSeed, 4),
                    bestRuntime.algorithmName, formatScalarMeanStd(bestRuntime.runtimeMillis, bestRuntime.runtimeMillisStd, multiSeed, 2)
            ));

            if (bestMae != null && bestMae.truthMae != null) {
                findings.add(String.format(
                        Locale.US,
                        "TRO truth-discovery accuracy: %s achieves the lowest Truth MAE (%s).",
                        bestMae.algorithmName, formatScalarMeanStd(bestMae.truthMae.doubleValue(), bestMae.truthMaeStd, multiSeed, 4)
                ));
            }

            if (ranked.size() >= 3) {
                findings.add(String.format(
                        Locale.US,
                        "Top-3 ranking by %s: %s > %s > %s.",
                        metricLabelEn(focusMetric),
                        ranked.get(0).algorithmName,
                        ranked.get(1).algorithmName,
                        ranked.get(2).algorithmName
                ));
            }

            StringBuilder ltx = new StringBuilder();
            ltx.append("Across the ").append(LatexReportExporter.escapeLatex(scenarioName))
                    .append(" benchmark evaluating ").append(stats.size()).append(" scheduling algorithms");
            if (multiSeed) {
                ltx.append(" over ").append(seedCount).append(" random seeds (mean $\\pm$ std)");
            }
            ltx.append(", ").append(formatLatexAlgo(top.algorithmName, citeKeyByAlgo))
                    .append(" achieves the strongest performance on ").append(metricLabelEn(focusMetric))
                    .append(", attaining a completion rate of ")
                    .append(formatLatexPercentMeanStd(top.completionRate, top.completionRateStd, multiSeed))
                    .append(", total travel distance of ")
                    .append(formatLatexScalarMeanStd(top.totalTravelDistance, top.totalTravelDistanceStd, multiSeed, 2))
                    .append(", total cost of ")
                    .append(formatLatexScalarMeanStd(top.totalCost, top.totalCostStd, multiSeed, 2))
                    .append(", and workload Gini of ")
                    .append(formatLatexScalarMeanStd(top.workloadGini, top.workloadGiniStd, multiSeed, 4))
                    .append(".");
            if (!top.algorithmName.equals(baseline.algorithmName)) {
                ltx.append(" Relative to baseline ").append(formatLatexAlgo(baseline.algorithmName, citeKeyByAlgo))
                        .append(" (completion ")
                        .append(formatLatexPercentMeanStd(baseline.completionRate, baseline.completionRateStd, multiSeed))
                        .append(", distance ")
                        .append(formatLatexScalarMeanStd(baseline.totalTravelDistance, baseline.totalTravelDistanceStd, multiSeed, 2))
                        .append("), ").append(LatexReportExporter.escapeLatex(top.algorithmName))
                        .append(String.format(Locale.US, " shifts completion rate by %+.2f percentage points and %s total travel distance by %.1f\\%%.",
                                compDeltaPp, distDelta >= 0.0 ? "reduces" : "increases", Math.abs(distReductionPct)));
            }
            if (bestMae != null && bestMae.truthMae != null) {
                ltx.append(" Under noisy sensing observations, ").append(formatLatexAlgo(bestMae.algorithmName, citeKeyByAlgo))
                        .append(" yields the lowest truth-discovery error (MAE ")
                        .append(formatLatexScalarMeanStd(bestMae.truthMae.doubleValue(), bestMae.truthMaeStd, multiSeed, 4))
                        .append(").");
            }
            appendAdditionalVerifiedMentionsEn(ltx, ranked, top.algorithmName, baseline.algorithmName,
                    bestMae == null ? null : bestMae.algorithmName, citeKeyByAlgo);
            latex = ltx.toString();
        }

        Map<String, Object> grounded = new LinkedHashMap<>();
        grounded.put("scenarioName", scenarioName);
        grounded.put("algorithmCount", Integer.valueOf(stats.size()));
        grounded.put("seedCount", Integer.valueOf(seedCount));
        grounded.put("multiSeed", Boolean.valueOf(multiSeed));
        grounded.put("focusMetric", focusMetric);
        grounded.put("topAlgorithm", top.algorithmName);
        grounded.put("baselineAlgorithm", baseline.algorithmName);

        Map<String, Object> topVsBase = new LinkedHashMap<>();
        topVsBase.put("completionRateDeltaPp", Double.valueOf(round4(compDeltaPp)));
        topVsBase.put("travelDistanceDelta", Double.valueOf(round4(distDelta)));
        topVsBase.put("travelDistanceReductionPct", Double.valueOf(round4(distReductionPct)));
        topVsBase.put("costDelta", Double.valueOf(round4(costDelta)));
        topVsBase.put("costChangePct", Double.valueOf(round4(costChangePct)));
        topVsBase.put("giniDelta", Double.valueOf(round4(giniDelta)));
        if (maeDelta != null) {
            topVsBase.put("truthMaeDelta", Double.valueOf(round4(maeDelta.doubleValue())));
        }
        grounded.put("topVsBaseline", topVsBase);

        Map<String, Object> bestMap = new LinkedHashMap<>();
        bestMap.put("completionRate", leaderMap(bestComp.algorithmName, bestComp.completionRate));
        bestMap.put("totalTravelDistance", leaderMap(bestDist.algorithmName, bestDist.totalTravelDistance));
        bestMap.put("totalCost", leaderMap(bestCost.algorithmName, bestCost.totalCost));
        bestMap.put("workloadGini", leaderMap(bestGini.algorithmName, bestGini.workloadGini));
        bestMap.put("runtimeMillis", leaderMap(bestRuntime.algorithmName, bestRuntime.runtimeMillis));
        if (bestMae != null && bestMae.truthMae != null) {
            bestMap.put("truthMae", leaderMap(bestMae.algorithmName, bestMae.truthMae.doubleValue()));
        }
        grounded.put("bestByMetric", bestMap);

        List<Map<String, Object>> rankingList = new ArrayList<>();
        for (int i = 0; i < ranked.size(); i++) {
            BenchmarkAlgoStat s = ranked.get(i);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("rank", Integer.valueOf(i + 1));
            row.put("algorithmName", s.algorithmName);
            row.put("completionRate", Double.valueOf(round4(s.completionRate)));
            row.put("completionRateStd", Double.valueOf(round4(s.completionRateStd)));
            row.put("totalTravelDistance", Double.valueOf(round4(s.totalTravelDistance)));
            row.put("totalTravelDistanceStd", Double.valueOf(round4(s.totalTravelDistanceStd)));
            row.put("totalCost", Double.valueOf(round4(s.totalCost)));
            row.put("workloadGini", Double.valueOf(round4(s.workloadGini)));
            row.put("runtimeMillis", Double.valueOf(round4(s.runtimeMillis)));
            if (s.truthMae != null) {
                row.put("truthMae", Double.valueOf(round4(s.truthMae.doubleValue())));
            }
            rankingList.add(row);
        }
        grounded.put("rankings", rankingList);

        StringBuilder tableMd = new StringBuilder();
        tableMd.append("| Rank | Algorithm | Completion | Travel Dist | Cost | Gini | Runtime (ms) |\n");
        tableMd.append("| ---: | --- | ---: | ---: | ---: | ---: | ---: |\n");
        for (int i = 0; i < ranked.size(); i++) {
            BenchmarkAlgoStat s = ranked.get(i);
            tableMd.append("| ").append(i + 1)
                    .append(" | ").append(s.algorithmName)
                    .append(" | ").append(formatPercentMeanStd(s.completionRate, s.completionRateStd, multiSeed))
                    .append(" | ").append(formatScalarMeanStd(s.totalTravelDistance, s.totalTravelDistanceStd, multiSeed, 2))
                    .append(" | ").append(formatScalarMeanStd(s.totalCost, s.totalCostStd, multiSeed, 2))
                    .append(" | ").append(formatScalarMeanStd(s.workloadGini, s.workloadGiniStd, multiSeed, 4))
                    .append(" | ").append(formatScalarMeanStd(s.runtimeMillis, s.runtimeMillisStd, multiSeed, 2))
                    .append(" |\n");
        }

        return buildResponse(title, executiveSummary, findings, latex, tableMd.toString(), citedPapers, grounded, lang);
    }

    // -------------------------------------------------------------------------
    // 2. SWEEP Analysis
    // -------------------------------------------------------------------------

    private ExperimentAnalysisResponse analyzeSweep(ExperimentAnalysisRequest req, String lang) {
        JsonNode root = toJsonNode(req.getPayload());
        if (isEmptyNode(root)) {
            throw new IllegalArgumentException("SWEEP analysis requires a non-empty payload containing 'report' or 'points'");
        }
        JsonNode reportNode = root.has("report") && root.get("report").isObject() ? root.get("report") : root;
        JsonNode pointsNode = reportNode.get("points");
        if (pointsNode == null || !pointsNode.isArray() || pointsNode.size() == 0) {
            throw new IllegalArgumentException("SWEEP payload must contain a non-empty 'points' array");
        }

        String paramName = textOr(reportNode, "parameter", "PARAMETER");
        String paramLabel = textOr(reportNode, "parameterLabel", paramName);
        String paramUnit = textOr(reportNode, "parameterUnit", "");
        String scenarioSource = textOr(reportNode, "scenarioSource", "CrowdOS");
        String payloadMetric = textOr(root, "metric", "completionRate");
        final String focusMetric = normalizeFocusMetric(req.getFocusMetric(), payloadMetric);
        final boolean higherBetter = isHigherBetter(focusMetric);

        int seedCount = 1;
        JsonNode seedsNode = reportNode.get("seeds");
        if (seedsNode != null && seedsNode.isArray() && seedsNode.size() > 0) {
            seedCount = seedsNode.size();
        }

        List<SweepPointRecord> points = new ArrayList<>();
        Set<String> algoNameSet = new LinkedHashSet<>();
        JsonNode algosNode = reportNode.get("algorithms");
        if (algosNode != null && algosNode.isArray()) {
            for (JsonNode a : algosNode) {
                if (a.isTextual() && !a.asText().trim().isEmpty()) {
                    algoNameSet.add(a.asText().trim());
                }
            }
        }

        for (JsonNode p : pointsNode) {
            double paramVal = p.path("parameterValue").asDouble(0.0);
            String pLabel = textOr(p, "parameterLabel", String.format(Locale.US, "%.2f", paramVal));
            Map<String, double[]> algoValues = new LinkedHashMap<>();
            JsonNode metricsArr = p.get("algorithmMetrics");
            if (metricsArr != null && metricsArr.isArray()) {
                for (JsonNode am : metricsArr) {
                    String algo = textOr(am, "algorithmName", "");
                    if (algo.isEmpty()) {
                        continue;
                    }
                    algoNameSet.add(algo);
                    double[] ms = extractMetricMeanStd(am, focusMetric);
                    if (ms != null) {
                        algoValues.put(algo, ms);
                    }
                }
            }
            points.add(new SweepPointRecord(paramVal, pLabel, algoValues));
        }

        Collections.sort(points, new Comparator<SweepPointRecord>() {
            @Override
            public int compare(SweepPointRecord a, SweepPointRecord b) {
                return Double.compare(a.value, b.value);
            }
        });

        List<String> algorithms = new ArrayList<>(algoNameSet);
        if (algorithms.isEmpty()) {
            throw new IllegalArgumentException("SWEEP payload contains no algorithm metrics across sweep points");
        }

        SweepPointRecord startPt = points.get(0);
        SweepPointRecord endPt = points.get(points.size() - 1);
        boolean lowValueIsHarsh = "PRIVACY_EPSILON".equalsIgnoreCase(paramName)
                || "PARTICIPANT_COUNT".equalsIgnoreCase(paramName)
                || "RELIABILITY_FLOOR".equalsIgnoreCase(paramName)
                || "BUDGET_SCALE".equalsIgnoreCase(paramName);
        SweepPointRecord extremePt = lowValueIsHarsh ? startPt : endPt;

        List<SweepTrendStat> trends = new ArrayList<>();
        for (String algo : algorithms) {
            List<Double> xs = new ArrayList<>();
            List<Double> ys = new ArrayList<>();
            double startMean = Double.NaN;
            double startStd = 0.0;
            double endMean = Double.NaN;
            double endStd = 0.0;
            for (SweepPointRecord pt : points) {
                double[] ms = pt.algoValues.get(algo);
                if (ms != null) {
                    xs.add(Double.valueOf(pt.value));
                    ys.add(Double.valueOf(ms[0]));
                    if (Double.isNaN(startMean)) {
                        startMean = ms[0];
                        startStd = ms[1];
                    }
                    endMean = ms[0];
                    endStd = ms[1];
                }
            }
            if (ys.isEmpty()) {
                continue;
            }
            double sum = 0.0;
            for (Double y : ys) {
                sum += y.doubleValue();
            }
            double avg = sum / ys.size();
            double delta = endMean - startMean;
            double slope = computeOlsSlope(xs, ys);
            trends.add(new SweepTrendStat(algo, startMean, startStd, endMean, endStd, delta, slope, avg));
        }
        if (trends.isEmpty()) {
            throw new IllegalArgumentException("SWEEP payload has no finite values for metric: " + focusMetric);
        }

        String bestAtStart = pickWinnerAtPoint(startPt, algorithms, higherBetter, true);
        String worstAtStart = pickWinnerAtPoint(startPt, algorithms, higherBetter, false);
        String bestAtEnd = pickWinnerAtPoint(endPt, algorithms, higherBetter, true);
        String worstAtEnd = pickWinnerAtPoint(endPt, algorithms, higherBetter, false);
        String bestAtExtreme = pickWinnerAtPoint(extremePt, algorithms, higherBetter, true);
        String worstAtExtreme = pickWinnerAtPoint(extremePt, algorithms, higherBetter, false);

        SweepTrendStat bestOverall = trends.get(0);
        SweepTrendStat mostStable = trends.get(0);
        for (SweepTrendStat t : trends) {
            if (higherBetter ? (t.avgMean > bestOverall.avgMean) : (t.avgMean < bestOverall.avgMean)) {
                bestOverall = t;
            }
            if (Math.abs(t.delta) < Math.abs(mostStable.delta)) {
                mostStable = t;
            }
        }

        List<CitedPaperInfo> citedPapers = resolveVerifiedCitations(algorithms);
        Map<String, String> citeKeyByAlgo = mapCiteKeys(citedPapers);

        boolean zh = "zh".equals(lang);
        boolean isPct = isPercentMetric(focusMetric);
        String title = nonBlankOr(req.getTitle(), zh
                ? ("参数敏感性扫描分析：" + paramLabel + " (" + metricLabelZh(focusMetric) + ")")
                : ("Parameter Sensitivity Sweep Analysis: " + paramLabel + " (" + metricLabelEn(focusMetric) + ")"));

        double[] extremeBestVal = extremePt.algoValues.get(bestAtExtreme);
        double[] extremeWorstVal = extremePt.algoValues.get(worstAtExtreme);

        String executiveSummary;
        List<String> findings = new ArrayList<>();
        String latex;

        if (zh) {
            executiveSummary = String.format(
                    Locale.US,
                    "在 %s 上对参数 %s 进行 %d 个采样点（%s 至 %s，每点 %d 组种子）敏感性扫描，评估 %d 种算法的 %s 表现：%s 取得最优全区间均值（%s），在极端压力点 %s=%s 下 %s 表现最佳（%s）。",
                    scenarioSource, paramLabel, points.size(), startPt.label, endPt.label, seedCount,
                    trends.size(), metricLabelZh(focusMetric),
                    bestOverall.algorithmName, formatMetricValue(focusMetric, bestOverall.avgMean),
                    paramLabel, extremePt.label,
                    bestAtExtreme, extremeBestVal == null ? "-" : formatMetricMeanStd(focusMetric, extremeBestVal[0], extremeBestVal[1], seedCount > 1)
            );

            for (SweepTrendStat t : trends) {
                String deltaStr = isPct
                        ? String.format(Locale.US, "%+.2f pp", t.delta * 100.0)
                        : String.format(Locale.US, "%+.4f", t.delta);
                String slopeStr = isPct
                        ? String.format(Locale.US, "%+.2f pp/unit", t.slope * 100.0)
                        : String.format(Locale.US, "%+.4f/unit", t.slope);
                findings.add(String.format(
                        Locale.US,
                        "%s 随 %s 从 %s 增至 %s：%s 由 %s 变化至 %s（净变化 %s，线性斜率 %s）。",
                        t.algorithmName, paramLabel, startPt.label, endPt.label,
                        metricLabelZh(focusMetric),
                        formatMetricMeanStd(focusMetric, t.startMean, t.startStd, seedCount > 1),
                        formatMetricMeanStd(focusMetric, t.endMean, t.endStd, seedCount > 1),
                        deltaStr, slopeStr
                ));
            }

            if (bestAtExtreme != null && worstAtExtreme != null && !bestAtExtreme.equals(worstAtExtreme)
                    && extremeBestVal != null && extremeWorstVal != null) {
                double gap = extremeBestVal[0] - extremeWorstVal[0];
                findings.add(String.format(
                        Locale.US,
                        "极端参数点（%s = %s）对比：最优算法 %s（%s）显著优于最弱算法 %s（%s），差值为 %s。",
                        paramLabel, extremePt.label,
                        bestAtExtreme, formatMetricValue(focusMetric, extremeBestVal[0]),
                        worstAtExtreme, formatMetricValue(focusMetric, extremeWorstVal[0]),
                        isPct ? String.format(Locale.US, "%+.2f pp", gap * 100.0) : String.format(Locale.US, "%+.4f", gap)
                ));
            }

            findings.add(String.format(
                    Locale.US,
                    "参数鲁棒性：%s 对 %s 变化波动幅度最小（起止绝对差 %s），全区间稳定性最高。",
                    mostStable.algorithmName, paramLabel,
                    isPct ? String.format(Locale.US, "%.2f pp", Math.abs(mostStable.delta) * 100.0)
                            : String.format(Locale.US, "%.4f", Math.abs(mostStable.delta))
            ));

            StringBuilder ltx = new StringBuilder();
            ltx.append("在 ").append(LatexReportExporter.escapeLatex(scenarioSource))
                    .append(" 上围绕 ").append(LatexReportExporter.escapeLatex(paramLabel))
                    .append("（范围 ").append(LatexReportExporter.escapeLatex(startPt.label))
                    .append(" 至 ").append(LatexReportExporter.escapeLatex(endPt.label))
                    .append("，共 ").append(points.size()).append(" 个测试点、每点 ").append(seedCount)
                    .append(" 组随机种子）开展敏感性实验。整体而言，")
                    .append(formatLatexAlgo(bestOverall.algorithmName, citeKeyByAlgo))
                    .append(" 在").append(metricLabelZh(focusMetric)).append("上取得最优跨区间均值（")
                    .append(formatLatexMetricValue(focusMetric, bestOverall.avgMean)).append("）。");
            if (bestAtExtreme != null && extremeBestVal != null) {
                ltx.append("在最具挑战性的极端参数点（").append(LatexReportExporter.escapeLatex(paramLabel))
                        .append(" = ").append(LatexReportExporter.escapeLatex(extremePt.label)).append("）下，")
                        .append(formatLatexAlgo(bestAtExtreme, citeKeyByAlgo))
                        .append(" 依然保持 ")
                        .append(formatLatexMetricMeanStd(focusMetric, extremeBestVal[0], extremeBestVal[1], seedCount > 1));
                if (worstAtExtreme != null && !worstAtExtreme.equals(bestAtExtreme) && extremeWorstVal != null) {
                    ltx.append("，明显优于 ").append(formatLatexAlgo(worstAtExtreme, citeKeyByAlgo))
                            .append(" 的 ")
                            .append(formatLatexMetricMeanStd(focusMetric, extremeWorstVal[0], extremeWorstVal[1], seedCount > 1));
                }
                ltx.append("。");
            }
            ltx.append("同时，").append(formatLatexAlgo(mostStable.algorithmName, citeKeyByAlgo))
                    .append(" 表现出最低的参数敏感度（起止区间净变化 ")
                    .append(isPct ? String.format(Locale.US, "%+.2f\\%%", mostStable.delta * 100.0)
                            : String.format(Locale.US, "%+.4f", mostStable.delta))
                    .append("）。");
            latex = ltx.toString();
        } else {
            executiveSummary = String.format(
                    Locale.US,
                    "Sweeping %s across %d points (%s to %s, %d seeds/point) on %s evaluates %d algorithms on %s: %s achieves the best overall mean (%s), and under the harshest extreme (%s=%s), %s leads (%s).",
                    paramLabel, points.size(), startPt.label, endPt.label, seedCount,
                    scenarioSource, trends.size(), metricLabelEn(focusMetric),
                    bestOverall.algorithmName, formatMetricValue(focusMetric, bestOverall.avgMean),
                    paramLabel, extremePt.label,
                    bestAtExtreme, extremeBestVal == null ? "-" : formatMetricMeanStd(focusMetric, extremeBestVal[0], extremeBestVal[1], seedCount > 1)
            );

            for (SweepTrendStat t : trends) {
                String deltaStr = isPct
                        ? String.format(Locale.US, "%+.2f pp", t.delta * 100.0)
                        : String.format(Locale.US, "%+.4f", t.delta);
                String slopeStr = isPct
                        ? String.format(Locale.US, "%+.2f pp/unit", t.slope * 100.0)
                        : String.format(Locale.US, "%+.4f/unit", t.slope);
                findings.add(String.format(
                        Locale.US,
                        "%s from %s=%s to %s: %s moves from %s to %s (delta %s, OLS slope %s).",
                        t.algorithmName, paramLabel, startPt.label, endPt.label,
                        metricLabelEn(focusMetric),
                        formatMetricMeanStd(focusMetric, t.startMean, t.startStd, seedCount > 1),
                        formatMetricMeanStd(focusMetric, t.endMean, t.endStd, seedCount > 1),
                        deltaStr, slopeStr
                ));
            }

            if (bestAtExtreme != null && worstAtExtreme != null && !bestAtExtreme.equals(worstAtExtreme)
                    && extremeBestVal != null && extremeWorstVal != null) {
                double gap = extremeBestVal[0] - extremeWorstVal[0];
                findings.add(String.format(
                        Locale.US,
                        "At extreme operating point %s=%s: %s (%s) outperforms %s (%s) by %s.",
                        paramLabel, extremePt.label,
                        bestAtExtreme, formatMetricValue(focusMetric, extremeBestVal[0]),
                        worstAtExtreme, formatMetricValue(focusMetric, extremeWorstVal[0]),
                        isPct ? String.format(Locale.US, "%+.2f pp", gap * 100.0) : String.format(Locale.US, "%+.4f", gap)
                ));
            }

            findings.add(String.format(
                    Locale.US,
                    "Resilience: %s exhibits the smallest end-to-end variation (%s) across the %s range.",
                    mostStable.algorithmName,
                    isPct ? String.format(Locale.US, "%.2f pp", Math.abs(mostStable.delta) * 100.0)
                            : String.format(Locale.US, "%.4f", Math.abs(mostStable.delta)),
                    paramLabel
            ));

            StringBuilder ltx = new StringBuilder();
            ltx.append("Figure~\\ref{fig:sweep} evaluates sensitivity to ")
                    .append(LatexReportExporter.escapeLatex(paramLabel))
                    .append(" over ").append(points.size()).append(" operating points (")
                    .append(LatexReportExporter.escapeLatex(startPt.label)).append("--")
                    .append(LatexReportExporter.escapeLatex(endPt.label)).append(", ")
                    .append(seedCount).append(" seeds/point) on ")
                    .append(LatexReportExporter.escapeLatex(scenarioSource)).append(". Overall, ")
                    .append(formatLatexAlgo(bestOverall.algorithmName, citeKeyByAlgo))
                    .append(" attains the best cross-regime mean ")
                    .append(metricLabelEn(focusMetric)).append(" of ")
                    .append(formatLatexMetricValue(focusMetric, bestOverall.avgMean)).append(".");
            if (bestAtExtreme != null && extremeBestVal != null) {
                ltx.append(" At the stressed extreme (").append(LatexReportExporter.escapeLatex(paramLabel))
                        .append(" = ").append(LatexReportExporter.escapeLatex(extremePt.label)).append("), ")
                        .append(formatLatexAlgo(bestAtExtreme, citeKeyByAlgo))
                        .append(" sustains ")
                        .append(formatLatexMetricMeanStd(focusMetric, extremeBestVal[0], extremeBestVal[1], seedCount > 1));
                if (worstAtExtreme != null && !worstAtExtreme.equals(bestAtExtreme) && extremeWorstVal != null) {
                    ltx.append(", outperforming ").append(formatLatexAlgo(worstAtExtreme, citeKeyByAlgo))
                            .append(" (")
                            .append(formatLatexMetricMeanStd(focusMetric, extremeWorstVal[0], extremeWorstVal[1], seedCount > 1))
                            .append(")");
                }
                ltx.append(".");
            }
            ltx.append(" Furthermore, ").append(formatLatexAlgo(mostStable.algorithmName, citeKeyByAlgo))
                    .append(" shows the lowest net drift (")
                    .append(isPct ? String.format(Locale.US, "%+.2f\\%%", mostStable.delta * 100.0)
                            : String.format(Locale.US, "%+.4f", mostStable.delta))
                    .append(") across the swept parameter regime.");
            latex = ltx.toString();
        }

        Map<String, Object> grounded = new LinkedHashMap<>();
        grounded.put("parameter", paramName);
        grounded.put("parameterLabel", paramLabel);
        grounded.put("parameterUnit", paramUnit);
        grounded.put("scenarioSource", scenarioSource);
        grounded.put("focusMetric", focusMetric);
        grounded.put("pointCount", Integer.valueOf(points.size()));
        grounded.put("seedCount", Integer.valueOf(seedCount));
        grounded.put("startPointValue", Double.valueOf(startPt.value));
        grounded.put("endPointValue", Double.valueOf(endPt.value));
        grounded.put("extremePointValue", Double.valueOf(extremePt.value));
        grounded.put("bestAtStart", bestAtStart);
        grounded.put("worstAtStart", worstAtStart);
        grounded.put("bestAtEnd", bestAtEnd);
        grounded.put("worstAtEnd", worstAtEnd);
        grounded.put("bestAtExtreme", bestAtExtreme);
        grounded.put("worstAtExtreme", worstAtExtreme);
        grounded.put("bestOverallAlgorithm", bestOverall.algorithmName);
        grounded.put("mostResilientAlgorithm", mostStable.algorithmName);

        Map<String, Object> trendMap = new LinkedHashMap<>();
        for (SweepTrendStat t : trends) {
            Map<String, Object> tm = new LinkedHashMap<>();
            tm.put("startMean", Double.valueOf(round4(t.startMean)));
            tm.put("startStd", Double.valueOf(round4(t.startStd)));
            tm.put("endMean", Double.valueOf(round4(t.endMean)));
            tm.put("endStd", Double.valueOf(round4(t.endStd)));
            tm.put("delta", Double.valueOf(round4(t.delta)));
            tm.put("slope", Double.valueOf(round6(t.slope)));
            tm.put("avgMean", Double.valueOf(round4(t.avgMean)));
            trendMap.put(t.algorithmName, tm);
        }
        grounded.put("algorithmTrends", trendMap);

        StringBuilder tableMd = new StringBuilder();
        tableMd.append("| Algorithm | Start (").append(startPt.label).append(") | End (").append(endPt.label)
                .append(") | Delta | Slope | Mean |\n");
        tableMd.append("| --- | ---: | ---: | ---: | ---: | ---: |\n");
        for (SweepTrendStat t : trends) {
            tableMd.append("| ").append(t.algorithmName)
                    .append(" | ").append(formatMetricValue(focusMetric, t.startMean))
                    .append(" | ").append(formatMetricValue(focusMetric, t.endMean))
                    .append(" | ").append(isPct ? String.format(Locale.US, "%+.2f pp", t.delta * 100.0)
                            : String.format(Locale.US, "%+.4f", t.delta))
                    .append(" | ").append(String.format(Locale.US, "%+.4f", isPct ? t.slope * 100.0 : t.slope))
                    .append(" | ").append(formatMetricValue(focusMetric, t.avgMean))
                    .append(" |\n");
        }

        return buildResponse(title, executiveSummary, findings, latex, tableMd.toString(), citedPapers, grounded, lang);
    }

    // -------------------------------------------------------------------------
    // 3. INCENTIVE Analysis
    // -------------------------------------------------------------------------

    private ExperimentAnalysisResponse analyzeIncentive(ExperimentAnalysisRequest req, String lang) {
        JsonNode root = toJsonNode(req.getPayload());
        if (isEmptyNode(root) || !hasNonEmptyArray(root, "mechanisms")) {
            if (liveCrowdService != null) {
                IncentiveEvaluateRequest incReq = new IncentiveEvaluateRequest();
                incReq.setBudgetLimit(Double.valueOf(60.0));
                incReq.setUseCurrentParticipants(Boolean.valueOf(!liveCrowdService.listParticipants().isEmpty()));
                root = objectMapper.valueToTree(liveCrowdService.evaluateIncentives(incReq));
            } else {
                throw new IllegalArgumentException("INCENTIVE analysis requires a non-empty 'mechanisms' array in payload");
            }
        }

        double budgetLimit = root.path("budgetLimit").asDouble(60.0);
        int bidderCount = root.path("bidderCount").asInt(0);
        String source = textOr(root, "source", "SYNTHETIC_POOL");

        List<IncentiveRecord> records = new ArrayList<>();
        List<String> mechNames = new ArrayList<>();
        for (JsonNode m : root.get("mechanisms")) {
            String name = textOr(m, "mechanismName", "");
            if (name.isEmpty()) {
                continue;
            }
            mechNames.add(name);
            records.add(new IncentiveRecord(
                    name,
                    m.path("winnerCount").asInt(0),
                    m.path("totalPayment").asDouble(0.0),
                    m.path("totalValue").asDouble(0.0),
                    m.path("budgetUtilization").asDouble(0.0),
                    m.path("budgetFeasible").asBoolean(true),
                    m.path("platformUtility").asDouble(0.0),
                    m.path("totalWorkerUtility").asDouble(0.0),
                    m.path("avgWorkerUtility").asDouble(0.0),
                    m.path("irSatisfactionRate").asDouble(0.0),
                    m.path("maxTruthfulnessRegret").asDouble(0.0),
                    m.path("avgTruthfulnessRegret").asDouble(0.0),
                    m.path("truthfulnessPassRate").asDouble(0.0),
                    m.path("incentiveCompatible").asBoolean(false)
            ));
        }
        if (records.isEmpty()) {
            throw new IllegalArgumentException("INCENTIVE payload contains no valid mechanism summaries");
        }

        List<IncentiveRecord> truthful = new ArrayList<>();
        List<IncentiveRecord> nonTruthful = new ArrayList<>();
        for (IncentiveRecord r : records) {
            if (r.incentiveCompatible && r.maxTruthfulnessRegret <= 1e-6) {
                truthful.add(r);
            } else {
                nonTruthful.add(r);
            }
        }

        IncentiveRecord bestPlatform = records.get(0);
        IncentiveRecord bestWorker = records.get(0);
        IncentiveRecord bestTruthfulPlatform = truthful.isEmpty() ? bestPlatform : truthful.get(0);
        for (IncentiveRecord r : records) {
            if (r.platformUtility > bestPlatform.platformUtility) {
                bestPlatform = r;
            }
            if (r.avgWorkerUtility > bestWorker.avgWorkerUtility) {
                bestWorker = r;
            }
        }
        for (IncentiveRecord r : truthful) {
            if (r.platformUtility > bestTruthfulPlatform.platformUtility) {
                bestTruthfulPlatform = r;
            }
        }

        List<CitedPaperInfo> citedPapers = resolveVerifiedCitations(mechNames);
        Map<String, String> citeKeyByAlgo = mapCiteKeys(citedPapers);

        boolean zh = "zh".equals(lang);
        String title = nonBlankOr(req.getTitle(), zh
                ? "博弈激励机制经济性与真实性（IR/IC）审计分析"
                : "Game-Theoretic Incentive & Truthfulness (IR/IC) Audit Analysis");

        String executiveSummary;
        List<String> findings = new ArrayList<>();
        String latex;

        if (zh) {
            executiveSummary = String.format(
                    Locale.US,
                    "在预算上限 %.2f、%d 名竞标者（数据源：%s）的激励机制对比实验中，共审计 %d 种机制：%d 种满足个体理性（IR）与占优策略激励相容（DSIC，最大遗憾度 ≤ 1e-6），%d 种存在单边报价偏离套利空间。在满足 DSIC 的机制中，%s 取得最高平台效用（%.2f，预算利用率 %.1f%%）。",
                    budgetLimit, bidderCount, source, records.size(),
                    truthful.size(), nonTruthful.size(),
                    bestTruthfulPlatform.mechanismName, bestTruthfulPlatform.platformUtility,
                    bestTruthfulPlatform.budgetUtilization * 100.0
            );

            for (IncentiveRecord r : records) {
                findings.add(String.format(
                        Locale.US,
                        "%s：中标 %d 人，总支付 %.2f（预算利用率 %.1f%%，预算可行=%s），平台效用 %.2f，平均工人效用 %.2f，IR 满足率 %.1f%%，最大真实性遗憾度 %.6f（DSIC=%s）。",
                        r.mechanismName, r.winnerCount, r.totalPayment, r.budgetUtilization * 100.0,
                        r.budgetFeasible ? "是" : "否",
                        r.platformUtility, r.avgWorkerUtility,
                        r.irSatisfactionRate * 100.0, r.maxTruthfulnessRegret,
                        r.incentiveCompatible ? "通过" : "未通过"
                ));
            }

            if (!nonTruthful.isEmpty()) {
                IncentiveRecord bad = nonTruthful.get(0);
                findings.add(String.format(
                        Locale.US,
                        "防操纵对比：%s 的最大单边偏离遗憾度达 %.4f（真实性通过率 %.1f%%），验证了无临界支付保护的机制容易遭受战略虚报；而 %s 等 DSIC 机制将遗憾度严格压降至 0。",
                        bad.mechanismName, bad.maxTruthfulnessRegret, bad.truthfulnessPassRate * 100.0,
                        bestTruthfulPlatform.mechanismName
                ));
            }

            StringBuilder ltx = new StringBuilder();
            ltx.append(String.format(Locale.US,
                    "在预算约束 $B = %.2f$、参与竞标人数 $N = %d$ 的博弈激励审计实验中，我们对 %d 种激励机制进行了个体理性（IR）与占优策略激励相容（DSIC）数值检验。",
                    budgetLimit, bidderCount, records.size()));
            for (IncentiveRecord r : records) {
                ltx.append("其中，").append(formatLatexAlgo(r.mechanismName, citeKeyByAlgo))
                        .append(String.format(Locale.US,
                                " 的 IR 满足率为 %.1f\\%%、最大真实性遗憾度为 %.6f（%s）、平台效用为 %.2f、平均工人效用为 %.2f（预算利用率 %.1f\\%%）。",
                                r.irSatisfactionRate * 100.0,
                                r.maxTruthfulnessRegret,
                                r.incentiveCompatible ? "满足 DSIC" : "不满足 DSIC",
                                r.platformUtility,
                                r.avgWorkerUtility,
                                r.budgetUtilization * 100.0));
            }
            if (!truthful.isEmpty() && !nonTruthful.isEmpty()) {
                ltx.append("实验结果表明，").append(formatLatexAlgo(bestTruthfulPlatform.mechanismName, citeKeyByAlgo))
                        .append(" 在严格保障零偏离遗憾与预算可行性的同时取得了最优平台收益，有效规避了 ")
                        .append(LatexReportExporter.escapeLatex(nonTruthful.get(0).mechanismName))
                        .append(" 中的战略报价操纵风险。");
            }
            latex = ltx.toString();
        } else {
            executiveSummary = String.format(
                    Locale.US,
                    "Across %d bidders under budget limit %.2f (source: %s), %d of %d audited mechanisms satisfy Individual Rationality (IR) and Dominant-Strategy Incentive Compatibility (DSIC, max regret <= 1e-6), while %d exhibit positive unilateral bid-deviation regret. Among truthful mechanisms, %s delivers the highest platform utility (%.2f at %.1f%% budget utilization).",
                    bidderCount, budgetLimit, source, truthful.size(), records.size(), nonTruthful.size(),
                    bestTruthfulPlatform.mechanismName, bestTruthfulPlatform.platformUtility,
                    bestTruthfulPlatform.budgetUtilization * 100.0
            );

            for (IncentiveRecord r : records) {
                findings.add(String.format(
                        Locale.US,
                        "%s: %d winners, payment %.2f (%.1f%% budget utilization, feasible=%s), platform utility %.2f, avg worker utility %.2f, IR %.1f%%, max truthfulness regret %.6f (DSIC=%s).",
                        r.mechanismName, r.winnerCount, r.totalPayment, r.budgetUtilization * 100.0,
                        r.budgetFeasible, r.platformUtility, r.avgWorkerUtility,
                        r.irSatisfactionRate * 100.0, r.maxTruthfulnessRegret,
                        r.incentiveCompatible
                ));
            }

            if (!nonTruthful.isEmpty()) {
                IncentiveRecord bad = nonTruthful.get(0);
                findings.add(String.format(
                        Locale.US,
                        "Strategic manipulation gap: %s incurs a maximum unilateral deviation regret of %.4f (truthfulness pass rate %.1f%%), confirming vulnerability to bid inflation compared with zero-regret DSIC mechanisms such as %s.",
                        bad.mechanismName, bad.maxTruthfulnessRegret, bad.truthfulnessPassRate * 100.0,
                        bestTruthfulPlatform.mechanismName
                ));
            }

            StringBuilder ltx = new StringBuilder();
            ltx.append(String.format(Locale.US,
                    "Under a platform budget limit of $B = %.2f$ with $N = %d$ bidders, we audit %d incentive mechanisms for Individual Rationality (IR) and Dominant-Strategy Incentive Compatibility (DSIC).",
                    budgetLimit, bidderCount, records.size()));
            for (IncentiveRecord r : records) {
                ltx.append(" Specifically, ").append(formatLatexAlgo(r.mechanismName, citeKeyByAlgo))
                        .append(String.format(Locale.US,
                                " achieves %.1f\\%% IR satisfaction, maximum truthfulness regret of %.6f (%s), platform utility of %.2f, and average worker utility of %.2f (%.1f\\%% budget utilization).",
                                r.irSatisfactionRate * 100.0,
                                r.maxTruthfulnessRegret,
                                r.incentiveCompatible ? "DSIC-verified" : "non-truthful",
                                r.platformUtility,
                                r.avgWorkerUtility,
                                r.budgetUtilization * 100.0));
            }
            if (!truthful.isEmpty() && !nonTruthful.isEmpty()) {
                ltx.append(" These audit results confirm that ").append(formatLatexAlgo(bestTruthfulPlatform.mechanismName, citeKeyByAlgo))
                        .append(" preserves budget feasibility and zero deviation regret while eliminating the strategic overbidding vulnerability observed in ")
                        .append(LatexReportExporter.escapeLatex(nonTruthful.get(0).mechanismName))
                        .append(".");
            }
            latex = ltx.toString();
        }

        List<String> truthfulNames = new ArrayList<>();
        for (IncentiveRecord r : truthful) {
            truthfulNames.add(r.mechanismName);
        }
        List<String> nonTruthfulNames = new ArrayList<>();
        for (IncentiveRecord r : nonTruthful) {
            nonTruthfulNames.add(r.mechanismName);
        }

        Map<String, Object> grounded = new LinkedHashMap<>();
        grounded.put("budgetLimit", Double.valueOf(round4(budgetLimit)));
        grounded.put("bidderCount", Integer.valueOf(bidderCount));
        grounded.put("source", source);
        grounded.put("mechanismCount", Integer.valueOf(records.size()));
        grounded.put("truthfulMechanisms", truthfulNames);
        grounded.put("nonTruthfulMechanisms", nonTruthfulNames);
        grounded.put("bestPlatformUtilityMechanism", bestPlatform.mechanismName);
        grounded.put("bestTruthfulPlatformUtilityMechanism", bestTruthfulPlatform.mechanismName);
        grounded.put("bestWorkerUtilityMechanism", bestWorker.mechanismName);

        List<Map<String, Object>> mechList = new ArrayList<>();
        for (IncentiveRecord r : records) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("mechanismName", r.mechanismName);
            m.put("winnerCount", Integer.valueOf(r.winnerCount));
            m.put("irSatisfactionRate", Double.valueOf(round4(r.irSatisfactionRate)));
            m.put("maxTruthfulnessRegret", Double.valueOf(round6(r.maxTruthfulnessRegret)));
            m.put("incentiveCompatible", Boolean.valueOf(r.incentiveCompatible));
            m.put("platformUtility", Double.valueOf(round4(r.platformUtility)));
            m.put("avgWorkerUtility", Double.valueOf(round4(r.avgWorkerUtility)));
            m.put("budgetUtilization", Double.valueOf(round4(r.budgetUtilization)));
            m.put("budgetFeasible", Boolean.valueOf(r.budgetFeasible));
            mechList.add(m);
        }
        grounded.put("mechanisms", mechList);

        StringBuilder tableMd = new StringBuilder();
        tableMd.append("| Mechanism | Winners | IR Rate | Max Regret | DSIC | Platform Util | Avg Worker Util | Budget Util |\n");
        tableMd.append("| --- | ---: | ---: | ---: | :---: | ---: | ---: | ---: |\n");
        for (IncentiveRecord r : records) {
            tableMd.append("| ").append(r.mechanismName)
                    .append(" | ").append(r.winnerCount)
                    .append(" | ").append(String.format(Locale.US, "%.1f%%", r.irSatisfactionRate * 100.0))
                    .append(" | ").append(String.format(Locale.US, "%.6f", r.maxTruthfulnessRegret))
                    .append(" | ").append(r.incentiveCompatible ? "PASS" : "FAIL")
                    .append(" | ").append(String.format(Locale.US, "%.2f", r.platformUtility))
                    .append(" | ").append(String.format(Locale.US, "%.2f", r.avgWorkerUtility))
                    .append(" | ").append(String.format(Locale.US, "%.1f%%", r.budgetUtilization * 100.0))
                    .append(" |\n");
        }

        return buildResponse(title, executiveSummary, findings, latex, tableMd.toString(), citedPapers, grounded, lang);
    }

    // -------------------------------------------------------------------------
    // 4. PRIVACY_TRADEOFF Analysis
    // -------------------------------------------------------------------------

    private ExperimentAnalysisResponse analyzePrivacyTradeoff(ExperimentAnalysisRequest req, String lang) {
        JsonNode root = toJsonNode(req.getPayload());
        if (isEmptyNode(root) || !hasNonEmptyArray(root, "points")) {
            if (liveCrowdService != null) {
                PrivacyTradeoffRequest ptReq = new PrivacyTradeoffRequest();
                root = objectMapper.valueToTree(liveCrowdService.evaluatePrivacyTradeoff(ptReq));
            } else {
                throw new IllegalArgumentException("PRIVACY_TRADEOFF analysis requires a non-empty 'points' array in payload");
            }
        }

        String algorithm = textOr(root, "algorithm", "HeteroCollab");
        String preset = textOr(root, "preset", "HETERO_COLLAB");
        int seedsPerPoint = root.path("seedsPerPoint").asInt(1);

        List<PrivacyPointRecord> points = new ArrayList<>();
        for (JsonNode p : root.get("points")) {
            double eps = p.path("epsilon").asDouble(0.0);
            if (eps <= 0.0) {
                continue;
            }
            double theoretical = p.hasNonNull("theoreticalMeanPerturbation")
                    ? p.path("theoreticalMeanPerturbation").asDouble(2.0 / eps)
                    : (2.0 / eps);
            double empirical = p.path("meanPerturbationDistance").asDouble(0.0);
            double completion = p.path("completionRate").asDouble(0.0);
            double travel = p.path("totalTravelDistance").asDouble(0.0);
            double overhead = p.path("travelOverheadRatio").asDouble(0.0);
            points.add(new PrivacyPointRecord(eps, theoretical, empirical, completion, travel, overhead));
        }
        if (points.isEmpty()) {
            throw new IllegalArgumentException("PRIVACY_TRADEOFF payload contains no valid epsilon points");
        }

        Collections.sort(points, new Comparator<PrivacyPointRecord>() {
            @Override
            public int compare(PrivacyPointRecord a, PrivacyPointRecord b) {
                return Double.compare(a.epsilon, b.epsilon);
            }
        });

        PrivacyPointRecord strictest = points.get(0);
        PrivacyPointRecord loosest = points.get(points.size() - 1);
        PrivacyPointRecord knee = detectPrivacyKneePoint(points);

        double sumAbsGap = 0.0;
        double sumRelGap = 0.0;
        int relCount = 0;
        for (PrivacyPointRecord p : points) {
            double gap = Math.abs(p.empiricalPerturbation - p.theoreticalPerturbation);
            sumAbsGap += gap;
            if (p.theoreticalPerturbation > 1e-9) {
                sumRelGap += gap / p.theoreticalPerturbation;
                relCount++;
            }
        }
        double meanAbsGap = sumAbsGap / points.size();
        double meanRelGapPct = relCount > 0 ? (sumRelGap / relCount) * 100.0 : 0.0;

        List<CitedPaperInfo> citedPapers = resolveVerifiedCitations(Collections.singletonList(algorithm));
        Map<String, String> citeKeyByAlgo = mapCiteKeys(citedPapers);

        boolean zh = "zh".equals(lang);
        String title = nonBlankOr(req.getTitle(), zh
                ? ("地理差分隐私（Geo-DP）隐私-效用权衡分析：" + algorithm)
                : ("Geo-Indistinguishability Privacy-Utility Tradeoff Analysis: " + algorithm));

        String executiveSummary;
        List<String> findings = new ArrayList<>();
        String latex;

        if (zh) {
            executiveSummary = String.format(
                    Locale.US,
                    "在 %s 场景下对 %s 评估 %d 个隐私预算档位（ε ∈ [%.2f, %.2f]）：实测平面 Laplace 扰动位移与理论期望 2/ε 平均相对偏差为 %.1f%%；推荐折中拐点 ε = %.2f（实测扰动 %.2f，完成率 %.1f%%，路程开销比 %+.1f%%）。",
                    preset, algorithm, points.size(), strictest.epsilon, loosest.epsilon,
                    meanRelGapPct, knee.epsilon, knee.empiricalPerturbation,
                    knee.completionRate * 100.0, knee.travelOverheadRatio * 100.0
            );

            findings.add(String.format(
                    Locale.US,
                    "理论与实测一致性：在 ε ∈ [%.2f, %.2f] 区间内，理论期望扰动 2/ε（%.2f → %.2f）与实测平均扰动（%.2f → %.2f）高度吻合，平均绝对偏差 %.2f（%.1f%%）。",
                    strictest.epsilon, loosest.epsilon,
                    strictest.theoreticalPerturbation, loosest.theoreticalPerturbation,
                    strictest.empiricalPerturbation, loosest.empiricalPerturbation,
                    meanAbsGap, meanRelGapPct
            ));

            findings.add(String.format(
                    Locale.US,
                    "强隐私极限（ε = %.2f）：位置扰动达 %.2f，任务完成率为 %.1f%%，相对无扰动基线的路程开销比为 %+.1f%%；放宽至 ε = %.2f 后，路程开销比收敛至 %+.1f%%，完成率为 %.1f%%。",
                    strictest.epsilon, strictest.empiricalPerturbation,
                    strictest.completionRate * 100.0, strictest.travelOverheadRatio * 100.0,
                    loosest.epsilon, loosest.travelOverheadRatio * 100.0, loosest.completionRate * 100.0
            ));

            findings.add(String.format(
                    Locale.US,
                    "推荐运行拐点（Knee Point）：ε = %.2f 处以 %.2f 的有效位置保护半径（理论 2/ε = %.2f）实现了 %.1f%% 任务完成率与 %+.1f%% 路程开销比，兼顾隐私强度与调度效用。",
                    knee.epsilon, knee.empiricalPerturbation, knee.theoreticalPerturbation,
                    knee.completionRate * 100.0, knee.travelOverheadRatio * 100.0
            ));

            StringBuilder ltx = new StringBuilder();
            ltx.append("我们在 ").append(LatexReportExporter.escapeLatex(preset))
                    .append(" 场景下对 ").append(formatLatexAlgo(algorithm, citeKeyByAlgo))
                    .append(String.format(Locale.US,
                            " 评估了平面 Laplace 地理差分隐私（Geo-DP）在 $\\epsilon \\in [%.2f, %.2f]$ 区间内的隐私-效用权衡特性（每档 %d 组种子）。"
                                    + "实测平均位置扰动距离随 $\\epsilon$ 增大由 %.2f 下降至 %.2f，与理论期望 $2/\\epsilon$（%.2f 降至 %.2f）的平均相对偏差仅为 %.1f\\%%。"
                                    + "当隐私预算收紧至 $\\epsilon = %.2f$ 时，任务完成率为 %.1f\\%% 且额外移动路程开销比为 %+.1f\\%%；"
                                    + "在折中拐点 $\\epsilon = %.2f$ 处，系统保持 %.2f 的平均位置扰动半径，同时取得 %.1f\\%% 的完成率与 %+.1f\\%% 的路程开销比，实现了隐私保护与调度效率的良好平衡。",
                            strictest.epsilon, loosest.epsilon, seedsPerPoint,
                            strictest.empiricalPerturbation, loosest.empiricalPerturbation,
                            strictest.theoreticalPerturbation, loosest.theoreticalPerturbation, meanRelGapPct,
                            strictest.epsilon, strictest.completionRate * 100.0, strictest.travelOverheadRatio * 100.0,
                            knee.epsilon, knee.empiricalPerturbation, knee.completionRate * 100.0, knee.travelOverheadRatio * 100.0));
            latex = ltx.toString();
        } else {
            executiveSummary = String.format(
                    Locale.US,
                    "Evaluating Geo-DP location privacy for %s on %s across %d budgets (epsilon in [%.2f, %.2f]): empirical planar Laplace displacement tracks the theoretical 2/epsilon expectation within %.1f%% mean relative error. The recommended knee operating point is epsilon = %.2f (mean perturbation %.2f, completion rate %.1f%%, travel overhead %+.1f%%).",
                    algorithm, preset, points.size(), strictest.epsilon, loosest.epsilon,
                    meanRelGapPct, knee.epsilon, knee.empiricalPerturbation,
                    knee.completionRate * 100.0, knee.travelOverheadRatio * 100.0
            );

            findings.add(String.format(
                    Locale.US,
                    "Theory-vs-empirical fidelity: as epsilon rises from %.2f to %.2f, theoretical expected perturbation 2/epsilon drops from %.2f to %.2f while empirical mean perturbation drops from %.2f to %.2f (mean gap %.2f, %.1f%%).",
                    strictest.epsilon, loosest.epsilon,
                    strictest.theoreticalPerturbation, loosest.theoreticalPerturbation,
                    strictest.empiricalPerturbation, loosest.empiricalPerturbation,
                    meanAbsGap, meanRelGapPct
            ));

            findings.add(String.format(
                    Locale.US,
                    "Utility bounds: at strict privacy (epsilon=%.2f), completion rate is %.1f%% with %+.1f%% travel overhead ratio; at relaxed privacy (epsilon=%.2f), overhead settles to %+.1f%% with %.1f%% completion.",
                    strictest.epsilon, strictest.completionRate * 100.0, strictest.travelOverheadRatio * 100.0,
                    loosest.epsilon, loosest.travelOverheadRatio * 100.0, loosest.completionRate * 100.0
            ));

            findings.add(String.format(
                    Locale.US,
                    "Knee operating point: epsilon = %.2f balances %.2f empirical obfuscation radius (theoretical 2/epsilon = %.2f) against %.1f%% completion rate and %+.1f%% travel overhead.",
                    knee.epsilon, knee.empiricalPerturbation, knee.theoreticalPerturbation,
                    knee.completionRate * 100.0, knee.travelOverheadRatio * 100.0
            ));

            StringBuilder ltx = new StringBuilder();
            ltx.append("On ").append(LatexReportExporter.escapeLatex(preset))
                    .append(", we characterize the planar Laplace Geo-Indistinguishability privacy-utility tradeoff of ")
                    .append(formatLatexAlgo(algorithm, citeKeyByAlgo))
                    .append(String.format(Locale.US,
                            " over $\\epsilon \\in [%.2f, %.2f]$ (%d seeds/point). "
                                    + "Empirical mean perturbation decreases from %.2f to %.2f, closely tracking the theoretical $2/\\epsilon$ curve (%.2f to %.2f) with %.1f\\%% mean relative deviation. "
                                    + "Under strict privacy ($\\epsilon = %.2f$), task completion reaches %.1f\\%% with %+.1f\\%% travel overhead ratio; "
                                    + "at the elbow point $\\epsilon = %.2f$, the mechanism preserves a %.2f mean obfuscation radius while maintaining %.1f\\%% completion and %+.1f\\%% travel overhead.",
                            strictest.epsilon, loosest.epsilon, seedsPerPoint,
                            strictest.empiricalPerturbation, loosest.empiricalPerturbation,
                            strictest.theoreticalPerturbation, loosest.theoreticalPerturbation, meanRelGapPct,
                            strictest.epsilon, strictest.completionRate * 100.0, strictest.travelOverheadRatio * 100.0,
                            knee.epsilon, knee.empiricalPerturbation, knee.completionRate * 100.0, knee.travelOverheadRatio * 100.0));
            latex = ltx.toString();
        }

        Map<String, Object> grounded = new LinkedHashMap<>();
        grounded.put("algorithm", algorithm);
        grounded.put("preset", preset);
        grounded.put("pointCount", Integer.valueOf(points.size()));
        grounded.put("minEpsilon", Double.valueOf(round4(strictest.epsilon)));
        grounded.put("maxEpsilon", Double.valueOf(round4(loosest.epsilon)));
        grounded.put("kneeEpsilon", Double.valueOf(round4(knee.epsilon)));
        grounded.put("kneeCompletionRate", Double.valueOf(round4(knee.completionRate)));
        grounded.put("kneeTravelOverheadRatio", Double.valueOf(round4(knee.travelOverheadRatio)));
        grounded.put("kneeMeanPerturbation", Double.valueOf(round4(knee.empiricalPerturbation)));
        grounded.put("meanTheoryEmpiricalGap", Double.valueOf(round4(meanAbsGap)));
        grounded.put("meanTheoryEmpiricalRelErrorPct", Double.valueOf(round4(meanRelGapPct)));

        StringBuilder tableMd = new StringBuilder();
        tableMd.append("| Epsilon (ε) | Theory 2/ε | Empirical Perturb | Completion | Travel Dist | Travel Overhead |\n");
        tableMd.append("| ---: | ---: | ---: | ---: | ---: | ---: |\n");
        for (PrivacyPointRecord p : points) {
            tableMd.append("| ").append(String.format(Locale.US, "%.2f", p.epsilon))
                    .append(" | ").append(String.format(Locale.US, "%.2f", p.theoreticalPerturbation))
                    .append(" | ").append(String.format(Locale.US, "%.2f", p.empiricalPerturbation))
                    .append(" | ").append(String.format(Locale.US, "%.1f%%", p.completionRate * 100.0))
                    .append(" | ").append(String.format(Locale.US, "%.2f", p.totalTravelDistance))
                    .append(" | ").append(String.format(Locale.US, "%+.1f%%", p.travelOverheadRatio * 100.0))
                    .append(" |\n");
        }

        return buildResponse(title, executiveSummary, findings, latex, tableMd.toString(), citedPapers, grounded, lang);
    }

    // -------------------------------------------------------------------------
    // 5. LIVE_SNAPSHOT Analysis
    // -------------------------------------------------------------------------

    private ExperimentAnalysisResponse analyzeLiveSnapshot(ExperimentAnalysisRequest req, String lang) {
        JsonNode root = toJsonNode(req.getPayload());
        PrivacyConfigResponse livePrivacy = null;
        if (isEmptyNode(root) || (!root.has("health") && !root.has("tasks") && !root.has("participants"))) {
            if (liveCrowdService == null) {
                throw new IllegalArgumentException("LIVE_SNAPSHOT analysis requires payload or LiveCrowdService");
            }
            SystemSnapshotResponse snap = liveCrowdService.getSnapshot();
            livePrivacy = liveCrowdService.getPrivacyConfig();
            root = objectMapper.valueToTree(snap);
        } else if (liveCrowdService != null && !root.has("privacyConfig")) {
            try {
                livePrivacy = liveCrowdService.getPrivacyConfig();
            } catch (RuntimeException ignored) {
                livePrivacy = null;
            }
        }

        JsonNode health = root.path("health");
        JsonNode tasks = root.path("tasks");
        JsonNode participants = root.path("participants");
        JsonNode assignments = root.path("assignments");

        String activeAlgo = textOr(health, "activeAlgorithm", "DefaultAlgo");
        int totalTasks = health.has("totalTasks") ? health.path("totalTasks").asInt(0) : (tasks.isArray() ? tasks.size() : 0);
        int activeTasks = health.path("activeTasks").asInt(0);
        int completedTasks = health.path("completedTasks").asInt(0);
        int totalParticipants = health.has("totalParticipants")
                ? health.path("totalParticipants").asInt(0)
                : (participants.isArray() ? participants.size() : 0);
        int onlineParticipants = health.path("onlineParticipants").asInt(totalParticipants);
        int humanKindCount = health.path("humanParticipants").asInt(0);
        int virtualKindCount = health.path("virtualParticipants").asInt(0);
        int assignmentCount = assignments.isArray() ? assignments.size() : 0;

        int fleetHuman = 0;
        int fleetUav = 0;
        int fleetVehicle = 0;
        double batterySum = 0.0;
        double minBattery = Double.POSITIVE_INFINITY;
        int batteryCount = 0;
        int lowBatteryCount = 0;
        int depletedCount = 0;
        int maliciousCount = 0;

        if (participants.isArray() && participants.size() > 0) {
            for (JsonNode p : participants) {
                String nt = textOr(p, "nodeType", "HUMAN").toUpperCase(Locale.ROOT);
                if ("UAV".equals(nt)) {
                    fleetUav++;
                } else if ("VEHICLE".equals(nt)) {
                    fleetVehicle++;
                } else {
                    fleetHuman++;
                }
                double bat = p.path("batteryLevel").asDouble(100.0);
                batterySum += bat;
                batteryCount++;
                if (bat < minBattery) {
                    minBattery = bat;
                }
                if (bat <= 0.0) {
                    depletedCount++;
                } else if (bat < 25.0) {
                    lowBatteryCount++;
                }
                if (p.path("malicious").asBoolean(false)) {
                    maliciousCount++;
                }
            }
        } else {
            JsonNode ntc = health.path("nodeTypeCounts");
            fleetHuman = ntc.path("HUMAN").asInt(0);
            fleetUav = ntc.path("UAV").asInt(0);
            fleetVehicle = ntc.path("VEHICLE").asInt(0);
        }

        double avgBattery = batteryCount > 0 ? (batterySum / batteryCount) : 100.0;
        if (!Double.isFinite(minBattery)) {
            minBattery = batteryCount > 0 ? avgBattery : 0.0;
        }

        int evaluatedTasks = 0;
        int totalOutliers = 0;
        int totalSubmissions = 0;
        double maeSum = 0.0;
        int maeCount = 0;
        int taskCompletedCounted = 0;
        if (tasks.isArray()) {
            for (JsonNode t : tasks) {
                totalSubmissions += t.path("submissionCount").asInt(0);
                if ("COMPLETED".equalsIgnoreCase(t.path("status").asText(""))) {
                    taskCompletedCounted++;
                }
                JsonNode qr = t.get("qualityReport");
                if (qr != null && qr.isObject()) {
                    evaluatedTasks++;
                    JsonNode outliers = qr.get("outlierParticipantIds");
                    if (outliers != null && outliers.isArray()) {
                        totalOutliers += outliers.size();
                    }
                    if (t.hasNonNull("trueValue") && qr.hasNonNull("aggregatedNumericTruth")) {
                        double tv = t.get("trueValue").asDouble();
                        double est = qr.get("aggregatedNumericTruth").asDouble();
                        maeSum += Math.abs(est - tv);
                        maeCount++;
                    }
                }
            }
        }
        if (completedTasks == 0 && taskCompletedCounted > 0) {
            completedTasks = taskCompletedCounted;
        }
        double completionRate = totalTasks > 0 ? ((double) completedTasks / (double) totalTasks) : 0.0;
        Double avgTroMae = maeCount > 0 ? Double.valueOf(maeSum / maeCount) : null;

        boolean privacyEnabled = livePrivacy != null && livePrivacy.isEnabled();
        double privacyEpsilon = livePrivacy != null ? livePrivacy.getEpsilon() : 0.5;
        double meanPerturb = livePrivacy != null ? livePrivacy.getMeanPerturbationDistance() : 0.0;
        if (root.has("privacyConfig") && root.get("privacyConfig").isObject()) {
            JsonNode pc = root.get("privacyConfig");
            privacyEnabled = pc.path("enabled").asBoolean(privacyEnabled);
            privacyEpsilon = pc.path("epsilon").asDouble(privacyEpsilon);
            meanPerturb = pc.path("meanPerturbationDistance").asDouble(meanPerturb);
        }

        List<CitedPaperInfo> citedPapers = resolveVerifiedCitations(Collections.singletonList(activeAlgo));
        Map<String, String> citeKeyByAlgo = mapCiteKeys(citedPapers);

        boolean zh = "zh".equals(lang);
        String title = nonBlankOr(req.getTitle(), zh
                ? "CrowdOS 实景系统运行状态综合分析"
                : "CrowdOS Live System Operational Analysis");

        String executiveSummary;
        List<String> findings = new ArrayList<>();
        String latex;

        if (zh) {
            executiveSummary = String.format(
                    Locale.US,
                    "当前 CrowdOS 实景系统由 %s 算法驱动，共管理 %d 项任务（已完成 %d 项，完成率 %.1f%%，当前活跃派单边 %d 条）与 %d 名参与者（HUMAN %d / UAV %d / VEHICLE %d，平均电量 %.1f%%）；Geo-DP 位置隐私保护处于%s状态。",
                    activeAlgo, totalTasks, completedTasks, completionRate * 100.0, assignmentCount,
                    totalParticipants, fleetHuman, fleetUav, fleetVehicle, avgBattery,
                    privacyEnabled ? String.format(Locale.US, "开启（ε=%.2f）", privacyEpsilon) : "关闭"
            );

            findings.add(String.format(
                    Locale.US,
                    "异构车队构成：共 %d 名节点（在线 %d，真人 %d / 虚拟 %d），包含行人 HUMAN %d、无人机 UAV %d、车载 VEHICLE %d，标记恶意节点 %d 名。",
                    totalParticipants, onlineParticipants, humanKindCount, virtualKindCount,
                    fleetHuman, fleetUav, fleetVehicle, maliciousCount
            ));
            findings.add(String.format(
                    Locale.US,
                    "能源与续航健康：平均剩余电量 %.1f%%，最低电量 %.1f%%，低电量（<25%%）节点 %d 个，已耗尽节点 %d 个。",
                    avgBattery, minBattery, lowBatteryCount, depletedCount
            ));
            findings.add(String.format(
                    Locale.US,
                    "任务执行与 TRO 质检：总计 %d 项任务（活跃 %d / 已完成 %d，累计提交 %d 次）；已完成 TRO 真值评估 %d 项，识别离群提交者 %d 人次%s。",
                    totalTasks, activeTasks, completedTasks, totalSubmissions,
                    evaluatedTasks, totalOutliers,
                    avgTroMae != null ? String.format(Locale.US, "，平均真值 MAE = %.4f", avgTroMae.doubleValue()) : ""
            ));
            findings.add(String.format(
                    Locale.US,
                    "地理差分隐私（Geo-DP）：当前%s%s。",
                    privacyEnabled ? "已开启" : "未开启",
                    privacyEnabled
                            ? String.format(Locale.US, "（ε = %.2f，理论扰动 2/ε = %.2f，实测平均扰动 %.2f）",
                                    privacyEpsilon, 2.0 / Math.max(1e-6, privacyEpsilon), meanPerturb)
                            : "（采用精确坐标调度）"
            ));

            StringBuilder ltx = new StringBuilder();
            ltx.append("在 CrowdOS 实景运行快照中，系统采用 ").append(formatLatexAlgo(activeAlgo, citeKeyByAlgo))
                    .append(String.format(Locale.US,
                            " 编排 %d 名异构参与节点（HUMAN %d、UAV %d、VEHICLE %d）执行 %d 项空间感知任务，当前任务完成率为 %.1f\\%%（%d/%d），活跃调度边 %d 条。"
                                    + "节点平均剩余电量为 %.1f\\%%（最低 %.1f\\%%，耗尽 %d 个）。"
                                    + "在数据质量闭环方面，TRO 真值发现已评估 %d 项任务并检出 %d 人次离群提交%s。"
                                    + "位置隐私层面，地理差分隐私（Geo-DP）当前处于%s状态。",
                            totalParticipants, fleetHuman, fleetUav, fleetVehicle, totalTasks,
                            completionRate * 100.0, completedTasks, totalTasks, assignmentCount,
                            avgBattery, minBattery, depletedCount,
                            evaluatedTasks, totalOutliers,
                            avgTroMae != null ? String.format(Locale.US, "（平均真值 MAE 为 %.4f）", avgTroMae.doubleValue()) : "",
                            privacyEnabled
                                    ? String.format(Locale.US, "开启（$\\epsilon = %.2f$，实测平均扰动 %.2f）", privacyEpsilon, meanPerturb)
                                    : "关闭"));
            latex = ltx.toString();
        } else {
            executiveSummary = String.format(
                    Locale.US,
                    "The live CrowdOS deployment is running %s across %d tasks (%d completed, %.1f%% completion rate, %d active assignment edges) and %d participants (HUMAN %d / UAV %d / VEHICLE %d, mean battery %.1f%%), with Geo-DP location privacy %s.",
                    activeAlgo, totalTasks, completedTasks, completionRate * 100.0, assignmentCount,
                    totalParticipants, fleetHuman, fleetUav, fleetVehicle, avgBattery,
                    privacyEnabled ? String.format(Locale.US, "enabled (epsilon=%.2f)", privacyEpsilon) : "disabled"
            );

            findings.add(String.format(
                    Locale.US,
                    "Heterogeneous fleet: %d nodes (%d online; %d human, %d virtual) comprising %d HUMAN, %d UAV, and %d VEHICLE nodes (%d flagged malicious).",
                    totalParticipants, onlineParticipants, humanKindCount, virtualKindCount,
                    fleetHuman, fleetUav, fleetVehicle, maliciousCount
            ));
            findings.add(String.format(
                    Locale.US,
                    "Battery health: mean battery %.1f%%, minimum %.1f%%, %d low-battery (<25%%) and %d depleted nodes.",
                    avgBattery, minBattery, lowBatteryCount, depletedCount
            ));
            findings.add(String.format(
                    Locale.US,
                    "Task execution & TRO quality: %d total tasks (%d active, %d completed, %d submissions); %d TRO evaluations completed with %d detected outlier(s)%s.",
                    totalTasks, activeTasks, completedTasks, totalSubmissions,
                    evaluatedTasks, totalOutliers,
                    avgTroMae != null ? String.format(Locale.US, " and mean truth MAE %.4f", avgTroMae.doubleValue()) : ""
            ));
            findings.add(String.format(
                    Locale.US,
                    "Geo-DP privacy mode: %s%s.",
                    privacyEnabled ? "ENABLED" : "DISABLED",
                    privacyEnabled
                            ? String.format(Locale.US, " (epsilon=%.2f, theoretical 2/epsilon=%.2f, empirical mean perturbation=%.2f)",
                                    privacyEpsilon, 2.0 / Math.max(1e-6, privacyEpsilon), meanPerturb)
                            : " (exact coordinate dispatch)"
            ));

            StringBuilder ltx = new StringBuilder();
            ltx.append("In the live CrowdOS runtime snapshot, ").append(formatLatexAlgo(activeAlgo, citeKeyByAlgo))
                    .append(String.format(Locale.US,
                            " orchestrates %d heterogeneous participants (%d HUMAN, %d UAV, %d VEHICLE) over %d spatial tasks, attaining %.1f\\%% completion (%d/%d) with %d active assignment edges. "
                                    + "Mean fleet battery stands at %.1f\\%% (minimum %.1f\\%%, %d depleted). "
                                    + "TRO quality assurance has evaluated %d task(s) and flagged %d outlier submission(s)%s, while Geo-DP privacy is %s.",
                            totalParticipants, fleetHuman, fleetUav, fleetVehicle, totalTasks,
                            completionRate * 100.0, completedTasks, totalTasks, assignmentCount,
                            avgBattery, minBattery, depletedCount,
                            evaluatedTasks, totalOutliers,
                            avgTroMae != null ? String.format(Locale.US, " (mean truth MAE %.4f)", avgTroMae.doubleValue()) : "",
                            privacyEnabled
                                    ? String.format(Locale.US, "enabled ($\\epsilon = %.2f$, empirical mean perturbation %.2f)", privacyEpsilon, meanPerturb)
                                    : "disabled"));
            latex = ltx.toString();
        }

        Map<String, Object> fleetMap = new LinkedHashMap<>();
        fleetMap.put("HUMAN", Integer.valueOf(fleetHuman));
        fleetMap.put("UAV", Integer.valueOf(fleetUav));
        fleetMap.put("VEHICLE", Integer.valueOf(fleetVehicle));

        Map<String, Object> grounded = new LinkedHashMap<>();
        grounded.put("activeAlgorithm", activeAlgo);
        grounded.put("totalTasks", Integer.valueOf(totalTasks));
        grounded.put("activeTasks", Integer.valueOf(activeTasks));
        grounded.put("completedTasks", Integer.valueOf(completedTasks));
        grounded.put("taskCompletionRate", Double.valueOf(round4(completionRate)));
        grounded.put("totalParticipants", Integer.valueOf(totalParticipants));
        grounded.put("onlineParticipants", Integer.valueOf(onlineParticipants));
        grounded.put("fleetBreakdown", fleetMap);
        grounded.put("avgBatteryLevel", Double.valueOf(round4(avgBattery)));
        grounded.put("minBatteryLevel", Double.valueOf(round4(minBattery)));
        grounded.put("lowBatteryCount", Integer.valueOf(lowBatteryCount));
        grounded.put("depletedCount", Integer.valueOf(depletedCount));
        grounded.put("assignmentCount", Integer.valueOf(assignmentCount));
        grounded.put("evaluatedTaskCount", Integer.valueOf(evaluatedTasks));
        grounded.put("detectedOutlierCount", Integer.valueOf(totalOutliers));
        if (avgTroMae != null) {
            grounded.put("avgTroTruthMae", Double.valueOf(round4(avgTroMae.doubleValue())));
        }
        grounded.put("privacyEnabled", Boolean.valueOf(privacyEnabled));
        grounded.put("privacyEpsilon", Double.valueOf(round4(privacyEpsilon)));
        grounded.put("meanPerturbationDistance", Double.valueOf(round4(meanPerturb)));

        StringBuilder tableMd = new StringBuilder();
        tableMd.append("| Dimension | Value |\n");
        tableMd.append("| --- | --- |\n");
        tableMd.append("| Active Algorithm | ").append(activeAlgo).append(" |\n");
        tableMd.append("| Tasks (Completed / Total) | ").append(completedTasks).append(" / ").append(totalTasks)
                .append(String.format(Locale.US, " (%.1f%%)", completionRate * 100.0)).append(" |\n");
        tableMd.append("| Fleet (HUMAN / UAV / VEHICLE) | ").append(fleetHuman).append(" / ").append(fleetUav)
                .append(" / ").append(fleetVehicle).append(" |\n");
        tableMd.append("| Battery (Avg / Min) | ").append(String.format(Locale.US, "%.1f%% / %.1f%%", avgBattery, minBattery)).append(" |\n");
        tableMd.append("| TRO Evaluated / Outliers | ").append(evaluatedTasks).append(" / ").append(totalOutliers).append(" |\n");
        tableMd.append("| Geo-DP Privacy | ").append(privacyEnabled
                ? String.format(Locale.US, "ON (ε=%.2f, perturb=%.2f)", privacyEpsilon, meanPerturb) : "OFF").append(" |\n");

        return buildResponse(title, executiveSummary, findings, latex, tableMd.toString(), citedPapers, grounded, lang);
    }

    // -------------------------------------------------------------------------
    // Optional Constrained LLM Polishing
    // -------------------------------------------------------------------------

    private void tryPolishWithLlm(
            ExperimentAnalysisResponse resp,
            String apiKey,
            String baseUrl,
            String model) {
        try {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("model", model);

            ArrayNode messages = objectMapper.createArrayNode();
            ObjectNode sys = objectMapper.createObjectNode();
            sys.put("role", "system");

            Set<String> allowedKeys = new LinkedHashSet<>();
            for (CitedPaperInfo cp : resp.getCitedPapers()) {
                allowedKeys.add(cp.getCiteKey());
            }

            StringBuilder sysText = new StringBuilder();
            sysText.append("You are an academic paper writing assistant for CrowdOS 2.0 (NWPU). ")
                    .append("Polish the provided statistically grounded experimental summary into crisp publication-ready prose in ")
                    .append("zh".equals(resp.getLanguage()) ? "Simplified Chinese (for nwputhesis)" : "academic English (for IEEE TMC)")
                    .append(". STRICT RULES:\n")
                    .append("1. Preserve EVERY numerical value and ranking exactly from groundedMetrics.\n")
                    .append("2. NEVER invent or fabricate any paper citation, venue, author, or \\cite{...} key.\n")
                    .append("3. Allowed \\cite{...} keys ONLY: ").append(allowedKeys).append(".\n");
            if (allowedKeys.isEmpty()) {
                sysText.append("4. Because allowed cite keys are EMPTY, emit ZERO \\cite{...} commands and ZERO venue attributions such as 'IEEE TMC'.\n");
            }
            sysText.append("Return STRICT JSON object with keys: executiveSummary (string), keyFindings (array of strings), latexDiscussionSnippet (string).");
            sys.put("content", sysText.toString());
            messages.add(sys);

            ObjectNode user = objectMapper.createObjectNode();
            user.put("role", "user");
            ObjectNode inputData = objectMapper.createObjectNode();
            inputData.put("sourceType", resp.getSourceType());
            inputData.put("title", resp.getTitle());
            inputData.set("groundedMetrics", objectMapper.valueToTree(resp.getGroundedMetrics()));
            inputData.put("draftExecutiveSummary", resp.getExecutiveSummary());
            inputData.set("draftKeyFindings", objectMapper.valueToTree(resp.getKeyFindings()));
            inputData.put("draftLatexDiscussionSnippet", resp.getLatexDiscussionSnippet());
            inputData.set("verifiedCitations", objectMapper.valueToTree(resp.getCitedPapers()));
            user.put("content", objectMapper.writeValueAsString(inputData));
            messages.add(user);

            payload.set("messages", messages);

            String endpoint = resolveChatCompletionsUrl(baseUrl);
            HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(LLM_CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(LLM_READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);

            byte[] body = objectMapper.writeValueAsBytes(payload);
            String respText;
            try {
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body);
                    os.flush();
                }
                int status = conn.getResponseCode();
                InputStream stream = (status >= 200 && status < 300) ? conn.getInputStream() : conn.getErrorStream();
                respText = stream == null ? "" : readUtf8(stream);
                if (status < 200 || status >= 300) {
                    throw new IOException("HTTP " + status);
                }
            } finally {
                conn.disconnect();
            }

            JsonNode root = objectMapper.readTree(respText);
            JsonNode choices = root.get("choices");
            if (choices == null || !choices.isArray() || choices.size() == 0) {
                return;
            }
            String content = choices.get(0).path("message").path("content").asText("");
            if (content.trim().isEmpty()) {
                return;
            }

            JsonNode parsed = extractJsonObject(content);
            if (parsed == null || !parsed.isObject()) {
                return;
            }

            String polishedSummary = textOr(parsed, "executiveSummary", "");
            String polishedLatex = textOr(parsed, "latexDiscussionSnippet", "");
            List<String> polishedFindings = new ArrayList<>();
            JsonNode findingsNode = parsed.get("keyFindings");
            if (findingsNode != null && findingsNode.isArray()) {
                for (JsonNode item : findingsNode) {
                    if (item.isTextual() && !item.asText().trim().isEmpty()) {
                        polishedFindings.add(item.asText().trim());
                    }
                }
            }

            // Strict academic integrity guardrail on LLM output
            if (!polishedLatex.isEmpty() && !areCitationsStrictlyVerified(polishedLatex, allowedKeys)) {
                LOGGER.warn("LLM polished LaTeX contained unverified citations; retaining deterministic snippet");
                polishedLatex = "";
            }
            if (allowedKeys.isEmpty()) {
                if (polishedSummary.contains("IEEE TMC")) {
                    polishedSummary = "";
                }
                if (polishedLatex.contains("IEEE TMC")) {
                    polishedLatex = "";
                }
            }

            boolean applied = false;
            if (!polishedSummary.isEmpty()) {
                resp.setExecutiveSummary(polishedSummary);
                applied = true;
            }
            if (!polishedFindings.isEmpty()) {
                boolean safeFindings = true;
                if (allowedKeys.isEmpty()) {
                    for (String f : polishedFindings) {
                        if (f.contains("IEEE TMC") || f.contains("\\cite{")) {
                            safeFindings = false;
                            break;
                        }
                    }
                }
                if (safeFindings) {
                    resp.setKeyFindings(polishedFindings);
                    applied = true;
                }
            }
            if (!polishedLatex.isEmpty()) {
                resp.setLatexDiscussionSnippet(polishedLatex);
                applied = true;
            }
            if (applied) {
                resp.setUsedLlm(true);
                resp.setMarkdownReport(buildMarkdownReport(
                        resp.getTitle(),
                        resp.getExecutiveSummary(),
                        resp.getKeyFindings(),
                        "",
                        resp.getLatexDiscussionSnippet(),
                        resp.getCitedPapers(),
                        resp.getLanguage()
                ));
            }
        } catch (IOException | RuntimeException ex) {
            LOGGER.warn("LLM analysis polishing unavailable ({}); using deterministic grounded analysis", ex.getMessage());
        }
    }

    static boolean areCitationsStrictlyVerified(String latex, Set<String> allowedKeys) {
        Matcher m = LATEX_CITE_PATTERN.matcher(latex);
        while (m.find()) {
            String raw = m.group(1);
            String[] keys = raw.split(",");
            for (String k : keys) {
                String trimmed = k.trim();
                if (trimmed.isEmpty() || !allowedKeys.contains(trimmed)) {
                    return false;
                }
            }
        }
        return true;
    }

    // -------------------------------------------------------------------------
    // Helpers & Formatting
    // -------------------------------------------------------------------------

    private ExperimentAnalysisResponse buildResponse(
            String title,
            String executiveSummary,
            List<String> findings,
            String latex,
            String markdownTable,
            List<CitedPaperInfo> citedPapers,
            Map<String, Object> grounded,
            String lang) {
        ExperimentAnalysisResponse resp = new ExperimentAnalysisResponse();
        resp.setTitle(title);
        resp.setExecutiveSummary(executiveSummary);
        resp.setKeyFindings(findings);
        resp.setLatexDiscussionSnippet(latex);
        resp.setCitedPapers(citedPapers);
        resp.setGroundedMetrics(grounded);
        resp.setMarkdownReport(buildMarkdownReport(title, executiveSummary, findings, markdownTable, latex, citedPapers, lang));
        return resp;
    }

    private String buildMarkdownReport(
            String title,
            String executiveSummary,
            List<String> findings,
            String markdownTable,
            String latex,
            List<CitedPaperInfo> citedPapers,
            String lang) {
        boolean zh = "zh".equals(lang);
        StringBuilder md = new StringBuilder();
        md.append("# ").append(title).append("\n\n");
        md.append(zh ? "## 核心结论\n\n" : "## Executive Summary\n\n");
        md.append(executiveSummary).append("\n\n");
        md.append(zh ? "## 关键发现\n\n" : "## Key Findings\n\n");
        for (int i = 0; i < findings.size(); i++) {
            md.append(i + 1).append(". ").append(findings.get(i)).append('\n');
        }
        if (markdownTable != null && !markdownTable.trim().isEmpty()) {
            md.append('\n').append(zh ? "## 数据摘要\n\n" : "## Data Summary\n\n");
            md.append(markdownTable.trim()).append("\n");
        }
        md.append('\n').append(zh ? "## LaTeX 论文讨论片段\n\n" : "## LaTeX Discussion Snippet\n\n");
        md.append("```latex\n").append(latex).append("\n```\n\n");
        md.append(zh ? "## 已核验参考文献（@PaperReference）\n\n" : "## Verified References (@PaperReference)\n\n");
        if (citedPapers == null || citedPapers.isEmpty()) {
            md.append(zh
                    ? "_本次实验未涉及带 `@PaperReference` 标注的论文算法，已严格遵循学术零虚构原则，未生成虚构引用。_\n"
                    : "_No `@PaperReference`-annotated paper algorithms appear in this experiment; zero citations fabricated._\n");
        } else {
            for (CitedPaperInfo cp : citedPapers) {
                md.append("- **").append(cp.getAlgorithmName()).append("** (`\\cite{")
                        .append(cp.getCiteKey()).append("}`): ")
                        .append(cp.getAuthors()).append(". *").append(cp.getPaperTitle())
                        .append("*. ").append(cp.getVenue()).append(", ").append(cp.getYear()).append(".\n");
            }
        }
        return md.toString();
    }

    private void appendAdditionalVerifiedMentionsZh(
            StringBuilder ltx,
            List<BenchmarkAlgoStat> ranked,
            String topName,
            String baselineName,
            String maeName,
            Map<String, String> citeKeyByAlgo) {
        List<String> extra = new ArrayList<>();
        for (BenchmarkAlgoStat s : ranked) {
            if (citeKeyByAlgo.containsKey(s.algorithmName)
                    && !s.algorithmName.equals(topName)
                    && !s.algorithmName.equals(baselineName)
                    && !s.algorithmName.equals(maeName)) {
                extra.add(formatLatexAlgo(s.algorithmName, citeKeyByAlgo));
            }
        }
        if (!extra.isEmpty()) {
            ltx.append("其余参与对比的论文算法（").append(joinList(extra, "、"))
                    .append("）亦在同一实验协议下完成了对齐评估。");
        }
    }

    private void appendAdditionalVerifiedMentionsEn(
            StringBuilder ltx,
            List<BenchmarkAlgoStat> ranked,
            String topName,
            String baselineName,
            String maeName,
            Map<String, String> citeKeyByAlgo) {
        List<String> extra = new ArrayList<>();
        for (BenchmarkAlgoStat s : ranked) {
            if (citeKeyByAlgo.containsKey(s.algorithmName)
                    && !s.algorithmName.equals(topName)
                    && !s.algorithmName.equals(baselineName)
                    && !s.algorithmName.equals(maeName)) {
                extra.add(formatLatexAlgo(s.algorithmName, citeKeyByAlgo));
            }
        }
        if (!extra.isEmpty()) {
            ltx.append(" Additional literature baselines evaluated under the identical protocol include ")
                    .append(joinList(extra, ", ")).append(".");
        }
    }

    private List<BenchmarkAlgoStat> parseBenchmarkStats(JsonNode root, int defaultSeedCount) {
        List<BenchmarkAlgoStat> stats = new ArrayList<>();
        JsonNode agg = root.get("aggregatedResults");
        if (agg != null && agg.isArray() && agg.size() > 0) {
            for (JsonNode row : agg) {
                String name = textOr(row, "algorithmName", "");
                if (name.isEmpty()) {
                    continue;
                }
                int sc = row.path("seedCount").asInt(defaultSeedCount);
                double[] assign = extractMetricMeanStd(row, "assignmentRate");
                double[] comp = extractMetricMeanStd(row, "completionRate");
                double[] dist = extractMetricMeanStd(row, "totalTravelDistance");
                double[] avgDist = extractMetricMeanStd(row, "avgTravelDistance");
                double[] cost = extractMetricMeanStd(row, "totalCost");
                double[] gini = extractMetricMeanStd(row, "workloadGini");
                double[] runtime = extractMetricMeanStd(row, "runtimeMillis");
                double[] mae = extractMetricMeanStd(row, "truthMae");
                stats.add(new BenchmarkAlgoStat(
                        name,
                        textOr(row, "paperVenue", ""),
                        Math.max(1, sc),
                        assign != null ? assign[0] : 0.0, assign != null ? assign[1] : 0.0,
                        comp != null ? comp[0] : 0.0, comp != null ? comp[1] : 0.0,
                        dist != null ? dist[0] : 0.0, dist != null ? dist[1] : 0.0,
                        avgDist != null ? avgDist[0] : 0.0, avgDist != null ? avgDist[1] : 0.0,
                        cost != null ? cost[0] : 0.0, cost != null ? cost[1] : 0.0,
                        gini != null ? gini[0] : 0.0, gini != null ? gini[1] : 0.0,
                        runtime != null ? runtime[0] : 0.0, runtime != null ? runtime[1] : 0.0,
                        mae != null ? Double.valueOf(mae[0]) : null, mae != null ? mae[1] : 0.0
                ));
            }
            return stats;
        }

        JsonNode results = root.get("results");
        if (results != null && results.isArray()) {
            for (JsonNode row : results) {
                String name = textOr(row, "algorithmName", "");
                if (name.isEmpty()) {
                    continue;
                }
                Double mae = row.hasNonNull("truthMae") ? Double.valueOf(row.get("truthMae").asDouble()) : null;
                stats.add(new BenchmarkAlgoStat(
                        name,
                        textOr(row, "paperVenue", ""),
                        1,
                        row.path("assignmentRate").asDouble(0.0), 0.0,
                        row.path("completionRate").asDouble(0.0), 0.0,
                        row.path("totalTravelDistance").asDouble(0.0), 0.0,
                        row.path("avgTravelDistance").asDouble(0.0), 0.0,
                        row.path("totalCost").asDouble(0.0), 0.0,
                        row.path("workloadGini").asDouble(0.0), 0.0,
                        row.path("runtimeMillis").asDouble(0.0), 0.0,
                        mae, 0.0
                ));
            }
        }
        return stats;
    }

    private static double[] extractMetricMeanStd(JsonNode node, String fieldName) {
        if (node == null || !node.hasNonNull(fieldName)) {
            return null;
        }
        JsonNode field = node.get(fieldName);
        if (field.isObject()) {
            if (field.has("sampleCount") && field.path("sampleCount").asInt(1) <= 0) {
                return null;
            }
            double mean = field.path("mean").asDouble(Double.NaN);
            double std = field.path("stdDev").asDouble(0.0);
            if (!Double.isFinite(mean)) {
                return null;
            }
            return new double[]{mean, Double.isFinite(std) ? std : 0.0};
        }
        if (field.isNumber()) {
            double v = field.asDouble(Double.NaN);
            return Double.isFinite(v) ? new double[]{v, 0.0} : null;
        }
        return null;
    }

    private static BenchmarkAlgoStat selectBaseline(List<BenchmarkAlgoStat> ranked) {
        if (ranked.size() <= 1) {
            return ranked.get(0);
        }
        List<String> preferredBaselines = Arrays.asList("T_Most", "DefaultAlgo", "T_Random", "PTMost", "GGA_I");
        for (String bName : preferredBaselines) {
            for (BenchmarkAlgoStat s : ranked) {
                if (bName.equals(s.algorithmName) && !bName.equals(ranked.get(0).algorithmName)) {
                    return s;
                }
            }
        }
        return ranked.get(ranked.size() - 1);
    }

    private static BenchmarkAlgoStat bestByMetric(List<BenchmarkAlgoStat> stats, String metric, boolean higherBetter) {
        BenchmarkAlgoStat best = null;
        for (BenchmarkAlgoStat s : stats) {
            Double v = s.metricMean(metric);
            if (v == null) {
                continue;
            }
            if (best == null) {
                best = s;
            } else {
                Double bv = best.metricMean(metric);
                if (bv == null || (higherBetter ? v.doubleValue() > bv.doubleValue() : v.doubleValue() < bv.doubleValue())) {
                    best = s;
                }
            }
        }
        return best;
    }

    private static String pickWinnerAtPoint(
            SweepPointRecord point,
            List<String> algorithms,
            boolean higherBetter,
            boolean wantBest) {
        String picked = null;
        double pickedVal = 0.0;
        for (String algo : algorithms) {
            double[] ms = point.algoValues.get(algo);
            if (ms == null) {
                continue;
            }
            double v = ms[0];
            if (picked == null) {
                picked = algo;
                pickedVal = v;
            } else {
                boolean better = higherBetter ? (v > pickedVal) : (v < pickedVal);
                if (wantBest ? better : !better) {
                    picked = algo;
                    pickedVal = v;
                }
            }
        }
        return picked;
    }

    private static double computeOlsSlope(List<Double> xs, List<Double> ys) {
        int n = Math.min(xs.size(), ys.size());
        if (n < 2) {
            return 0.0;
        }
        double meanX = 0.0;
        double meanY = 0.0;
        for (int i = 0; i < n; i++) {
            meanX += xs.get(i).doubleValue();
            meanY += ys.get(i).doubleValue();
        }
        meanX /= n;
        meanY /= n;
        double num = 0.0;
        double den = 0.0;
        for (int i = 0; i < n; i++) {
            double dx = xs.get(i).doubleValue() - meanX;
            double dy = ys.get(i).doubleValue() - meanY;
            num += dx * dy;
            den += dx * dx;
        }
        return Math.abs(den) <= 1e-12 ? 0.0 : (num / den);
    }

    private static PrivacyPointRecord detectPrivacyKneePoint(List<PrivacyPointRecord> points) {
        if (points.size() == 1) {
            return points.get(0);
        }
        if (points.size() == 2) {
            return points.get(0).completionRate >= points.get(1).completionRate - 0.05 ? points.get(0) : points.get(1);
        }
        double minEps = points.get(0).epsilon;
        double maxEps = points.get(points.size() - 1).epsilon;
        double epsSpan = Math.max(1e-9, maxEps - minEps);

        double minLoss = Double.POSITIVE_INFINITY;
        double maxLoss = Double.NEGATIVE_INFINITY;
        double[] losses = new double[points.size()];
        for (int i = 0; i < points.size(); i++) {
            PrivacyPointRecord p = points.get(i);
            double loss = Math.max(0.0, p.travelOverheadRatio) + (1.0 - p.completionRate);
            losses[i] = loss;
            if (loss < minLoss) {
                minLoss = loss;
            }
            if (loss > maxLoss) {
                maxLoss = loss;
            }
        }
        double lossSpan = Math.max(1e-9, maxLoss - minLoss);

        // Pick interior point closest to utopia (low epsilon = strong privacy, low utility loss)
        PrivacyPointRecord best = points.get(1);
        double bestDist = Double.POSITIVE_INFINITY;
        for (int i = 1; i < points.size() - 1; i++) {
            double nx = (points.get(i).epsilon - minEps) / epsSpan;
            double ny = (losses[i] - minLoss) / lossSpan;
            double dist = Math.hypot(nx, ny);
            if (dist < bestDist) {
                bestDist = dist;
                best = points.get(i);
            }
        }
        return best;
    }

    private String resolveSourceType(String raw, Map<String, Object> payload) {
        if (raw == null || raw.trim().isEmpty()) {
            if (payload != null && !payload.isEmpty()) {
                if (payload.containsKey("mechanisms")) {
                    return SOURCE_INCENTIVE;
                }
                if (payload.containsKey("report")) {
                    return SOURCE_SWEEP;
                }
                if (payload.containsKey("points") && payload.containsKey("algorithm")) {
                    return SOURCE_PRIVACY_TRADEOFF;
                }
                if (payload.containsKey("points") && payload.containsKey("parameter")) {
                    return SOURCE_SWEEP;
                }
                if (payload.containsKey("results") || payload.containsKey("aggregatedResults")) {
                    return SOURCE_BENCHMARK;
                }
            }
            return SOURCE_LIVE_SNAPSHOT;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        if (!VALID_SOURCES.contains(normalized)) {
            throw new IllegalArgumentException(
                    "Unsupported sourceType '" + raw + "'. Expected one of: " + VALID_SOURCES
            );
        }
        return normalized;
    }

    private static String normalizeLanguage(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "zh";
        }
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        if (lower.startsWith("en")) {
            return "en";
        }
        return "zh";
    }

    private static String normalizeFocusMetric(String raw, String fallback) {
        String candidate = (raw == null || raw.trim().isEmpty()) ? fallback : raw.trim();
        if (candidate == null || candidate.trim().isEmpty()) {
            return "completionRate";
        }
        String lower = candidate.trim().toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
        if ("completionrate".equals(lower) || "completion".equals(lower)) {
            return "completionRate";
        }
        if ("assignmentrate".equals(lower) || "assignment".equals(lower)) {
            return "assignmentRate";
        }
        if ("totaltraveldistance".equals(lower) || "distance".equals(lower) || "traveldistance".equals(lower)) {
            return "totalTravelDistance";
        }
        if ("avgtraveldistance".equals(lower)) {
            return "avgTravelDistance";
        }
        if ("totalcost".equals(lower) || "cost".equals(lower)) {
            return "totalCost";
        }
        if ("workloadgini".equals(lower) || "gini".equals(lower)) {
            return "workloadGini";
        }
        if ("truthmae".equals(lower) || "mae".equals(lower)) {
            return "truthMae";
        }
        if ("runtimemillis".equals(lower) || "runtime".equals(lower)) {
            return "runtimeMillis";
        }
        return candidate.trim();
    }

    private static boolean isHigherBetter(String metric) {
        return "completionRate".equals(metric)
                || "assignmentRate".equals(metric)
                || "platformUtility".equals(metric)
                || "avgWorkerUtility".equals(metric)
                || "irSatisfactionRate".equals(metric)
                || "budgetUtilization".equals(metric);
    }

    private static boolean isPercentMetric(String metric) {
        return "completionRate".equals(metric)
                || "assignmentRate".equals(metric)
                || "irSatisfactionRate".equals(metric)
                || "budgetUtilization".equals(metric);
    }

    private static String metricLabelZh(String metric) {
        if ("completionRate".equals(metric)) return "任务完成率";
        if ("assignmentRate".equals(metric)) return "任务分配率";
        if ("totalTravelDistance".equals(metric)) return "总移动距离";
        if ("avgTravelDistance".equals(metric)) return "平均移动距离";
        if ("totalCost".equals(metric)) return "总成本";
        if ("workloadGini".equals(metric)) return "负载基尼系数";
        if ("truthMae".equals(metric)) return "真值估计 MAE";
        if ("runtimeMillis".equals(metric)) return "运行耗时 (ms)";
        return metric;
    }

    private static String metricLabelEn(String metric) {
        if ("completionRate".equals(metric)) return "completion rate";
        if ("assignmentRate".equals(metric)) return "assignment rate";
        if ("totalTravelDistance".equals(metric)) return "total travel distance";
        if ("avgTravelDistance".equals(metric)) return "average travel distance";
        if ("totalCost".equals(metric)) return "total cost";
        if ("workloadGini".equals(metric)) return "workload Gini";
        if ("truthMae".equals(metric)) return "truth-discovery MAE";
        if ("runtimeMillis".equals(metric)) return "runtime (ms)";
        return metric;
    }

    private static String formatMetricValue(String metric, double val) {
        if (isPercentMetric(metric)) {
            return String.format(Locale.US, "%.2f%%", val * 100.0);
        }
        if ("workloadGini".equals(metric) || "truthMae".equals(metric)) {
            return String.format(Locale.US, "%.4f", val);
        }
        return String.format(Locale.US, "%.2f", val);
    }

    private static String formatLatexMetricValue(String metric, double val) {
        if (isPercentMetric(metric)) {
            return String.format(Locale.US, "%.2f\\%%", val * 100.0);
        }
        if ("workloadGini".equals(metric) || "truthMae".equals(metric)) {
            return String.format(Locale.US, "%.4f", val);
        }
        return String.format(Locale.US, "%.2f", val);
    }

    private static String formatMetricMeanStd(String metric, double mean, double std, boolean showStd) {
        if (isPercentMetric(metric)) {
            return formatPercentMeanStd(mean, std, showStd);
        }
        int decimals = ("workloadGini".equals(metric) || "truthMae".equals(metric)) ? 4 : 2;
        return formatScalarMeanStd(mean, std, showStd, decimals);
    }

    private static String formatLatexMetricMeanStd(String metric, double mean, double std, boolean showStd) {
        if (isPercentMetric(metric)) {
            return formatLatexPercentMeanStd(mean, std, showStd);
        }
        int decimals = ("workloadGini".equals(metric) || "truthMae".equals(metric)) ? 4 : 2;
        return formatLatexScalarMeanStd(mean, std, showStd, decimals);
    }

    private static String formatPercentMeanStd(double mean, double std, boolean showStd) {
        if (showStd) {
            return String.format(Locale.US, "%.2f%% ± %.2f%%", mean * 100.0, std * 100.0);
        }
        return String.format(Locale.US, "%.2f%%", mean * 100.0);
    }

    private static String formatLatexPercentMeanStd(double mean, double std, boolean showStd) {
        if (showStd) {
            return String.format(Locale.US, "%.2f\\%% $\\pm$ %.2f\\%%", mean * 100.0, std * 100.0);
        }
        return String.format(Locale.US, "%.2f\\%%", mean * 100.0);
    }

    private static String formatScalarMeanStd(double mean, double std, boolean showStd, int decimals) {
        String fmt = showStd ? ("%." + decimals + "f ± %." + decimals + "f") : ("%." + decimals + "f");
        return showStd ? String.format(Locale.US, fmt, mean, std) : String.format(Locale.US, fmt, mean);
    }

    private static String formatLatexScalarMeanStd(double mean, double std, boolean showStd, int decimals) {
        String fmt = showStd ? ("%." + decimals + "f $\\pm$ %." + decimals + "f") : ("%." + decimals + "f");
        return showStd ? String.format(Locale.US, fmt, mean, std) : String.format(Locale.US, fmt, mean);
    }

    private static String formatLatexAlgo(String algoName, Map<String, String> citeKeyByAlgo) {
        String escaped = LatexReportExporter.escapeLatex(algoName);
        String key = citeKeyByAlgo.get(algoName);
        if (key != null && !key.isEmpty()) {
            return escaped + "~\\cite{" + key + "}";
        }
        return escaped;
    }

    private static Map<String, String> mapCiteKeys(List<CitedPaperInfo> citedPapers) {
        Map<String, String> map = new HashMap<>();
        for (CitedPaperInfo cp : citedPapers) {
            map.put(cp.getAlgorithmName(), cp.getCiteKey());
        }
        return map;
    }

    private static String buildUniqueCiteKey(AlgorithmEntry entry, Set<String> emittedKeys) {
        String firstAuthor = entry.getAuthors().split(",")[0].trim();
        String[] nameTokens = firstAuthor.split("\\s+");
        String surname = nameTokens.length > 0 ? nameTokens[nameTokens.length - 1] : "author";
        String cleanSurname = sanitizeKey(surname);
        String cleanAlgo = sanitizeKey(entry.getName());
        String yearPart = entry.getYear() > 0 ? String.valueOf(entry.getYear()) : "";
        String base = cleanSurname + yearPart + "_" + cleanAlgo;
        String candidate = base;
        int suffix = 2;
        while (!emittedKeys.add(candidate)) {
            candidate = base + "_" + suffix++;
        }
        return candidate;
    }

    private static String sanitizeKey(String text) {
        if (text == null) {
            return "ref";
        }
        String lower = text.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                sb.append(c);
            }
        }
        return sb.length() == 0 ? "ref" : sb.toString();
    }

    private JsonNode toJsonNode(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return null;
        }
        return objectMapper.valueToTree(payload);
    }

    private JsonNode extractJsonObject(String raw) {
        String trimmed = raw.trim();
        int start = trimmed.indexOf('{');
        int end = trimmed.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            return objectMapper.readTree(trimmed.substring(start, end + 1));
        } catch (IOException ex) {
            return null;
        }
    }

    private static boolean isEmptyNode(JsonNode node) {
        return node == null || node.isNull() || (node.isObject() && node.size() == 0);
    }

    private static boolean hasNonEmptyArray(JsonNode node, String field) {
        JsonNode child = node.get(field);
        return child != null && child.isArray() && child.size() > 0;
    }

    private static String textOr(JsonNode node, String field, String fallback) {
        if (node == null || !node.hasNonNull(field)) {
            return fallback;
        }
        String text = node.get(field).asText("").trim();
        return text.isEmpty() ? fallback : text;
    }

    private static Map<String, Object> leaderMap(String algo, double value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("algorithmName", algo);
        m.put("value", Double.valueOf(round4(value)));
        return m;
    }

    private static double round4(double v) {
        if (!Double.isFinite(v)) {
            return 0.0;
        }
        double r = Math.round(v * 10000.0) / 10000.0;
        return r == 0.0 ? 0.0 : r;
    }

    private static double round6(double v) {
        if (!Double.isFinite(v)) {
            return 0.0;
        }
        double r = Math.round(v * 1_000_000.0) / 1_000_000.0;
        return r == 0.0 ? 0.0 : r;
    }

    private static String safeTrim(String text) {
        return text == null ? "" : text.trim();
    }

    private static String nonBlankOr(String preferred, String fallback) {
        return (preferred != null && !preferred.trim().isEmpty()) ? preferred.trim() : fallback;
    }

    private static String firstNonBlank(String preferred, String fallback) {
        if (preferred != null && !preferred.trim().isEmpty()) {
            return preferred.trim();
        }
        return fallback == null ? "" : fallback.trim();
    }

    private static String joinList(List<String> items, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(sep);
            }
            sb.append(items.get(i));
        }
        return sb.toString();
    }

    private static String resolveChatCompletionsUrl(String baseUrl) {
        String normalized = baseUrl;
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.endsWith("/chat/completions")) {
            return normalized;
        }
        return normalized + "/chat/completions";
    }

    private static String readUtf8(InputStream in) throws IOException {
        try (InputStream stream = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int read;
            while ((read = stream.read(buf)) != -1) {
                out.write(buf, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static final class BenchmarkAlgoStat {
        final String algorithmName;
        final String paperVenue;
        final int seedCount;
        final double assignmentRate;
        final double assignmentRateStd;
        final double completionRate;
        final double completionRateStd;
        final double totalTravelDistance;
        final double totalTravelDistanceStd;
        final double avgTravelDistance;
        final double avgTravelDistanceStd;
        final double totalCost;
        final double totalCostStd;
        final double workloadGini;
        final double workloadGiniStd;
        final double runtimeMillis;
        final double runtimeMillisStd;
        final Double truthMae;
        final double truthMaeStd;

        BenchmarkAlgoStat(
                String algorithmName,
                String paperVenue,
                int seedCount,
                double assignmentRate, double assignmentRateStd,
                double completionRate, double completionRateStd,
                double totalTravelDistance, double totalTravelDistanceStd,
                double avgTravelDistance, double avgTravelDistanceStd,
                double totalCost, double totalCostStd,
                double workloadGini, double workloadGiniStd,
                double runtimeMillis, double runtimeMillisStd,
                Double truthMae, double truthMaeStd) {
            this.algorithmName = algorithmName;
            this.paperVenue = paperVenue;
            this.seedCount = seedCount;
            this.assignmentRate = assignmentRate;
            this.assignmentRateStd = assignmentRateStd;
            this.completionRate = completionRate;
            this.completionRateStd = completionRateStd;
            this.totalTravelDistance = totalTravelDistance;
            this.totalTravelDistanceStd = totalTravelDistanceStd;
            this.avgTravelDistance = avgTravelDistance;
            this.avgTravelDistanceStd = avgTravelDistanceStd;
            this.totalCost = totalCost;
            this.totalCostStd = totalCostStd;
            this.workloadGini = workloadGini;
            this.workloadGiniStd = workloadGiniStd;
            this.runtimeMillis = runtimeMillis;
            this.runtimeMillisStd = runtimeMillisStd;
            this.truthMae = truthMae;
            this.truthMaeStd = truthMaeStd;
        }

        Double metricMean(String metric) {
            if ("completionRate".equals(metric)) return Double.valueOf(completionRate);
            if ("assignmentRate".equals(metric)) return Double.valueOf(assignmentRate);
            if ("totalTravelDistance".equals(metric)) return Double.valueOf(totalTravelDistance);
            if ("avgTravelDistance".equals(metric)) return Double.valueOf(avgTravelDistance);
            if ("totalCost".equals(metric)) return Double.valueOf(totalCost);
            if ("workloadGini".equals(metric)) return Double.valueOf(workloadGini);
            if ("runtimeMillis".equals(metric)) return Double.valueOf(runtimeMillis);
            if ("truthMae".equals(metric)) return truthMae;
            return Double.valueOf(completionRate);
        }
    }

    private static final class SweepPointRecord {
        final double value;
        final String label;
        final Map<String, double[]> algoValues;

        SweepPointRecord(double value, String label, Map<String, double[]> algoValues) {
            this.value = value;
            this.label = label;
            this.algoValues = algoValues;
        }
    }

    private static final class SweepTrendStat {
        final String algorithmName;
        final double startMean;
        final double startStd;
        final double endMean;
        final double endStd;
        final double delta;
        final double slope;
        final double avgMean;

        SweepTrendStat(
                String algorithmName,
                double startMean, double startStd,
                double endMean, double endStd,
                double delta, double slope, double avgMean) {
            this.algorithmName = algorithmName;
            this.startMean = startMean;
            this.startStd = startStd;
            this.endMean = endMean;
            this.endStd = endStd;
            this.delta = delta;
            this.slope = slope;
            this.avgMean = avgMean;
        }
    }

    private static final class IncentiveRecord {
        final String mechanismName;
        final int winnerCount;
        final double totalPayment;
        final double totalValue;
        final double budgetUtilization;
        final boolean budgetFeasible;
        final double platformUtility;
        final double totalWorkerUtility;
        final double avgWorkerUtility;
        final double irSatisfactionRate;
        final double maxTruthfulnessRegret;
        final double avgTruthfulnessRegret;
        final double truthfulnessPassRate;
        final boolean incentiveCompatible;

        IncentiveRecord(
                String mechanismName,
                int winnerCount,
                double totalPayment,
                double totalValue,
                double budgetUtilization,
                boolean budgetFeasible,
                double platformUtility,
                double totalWorkerUtility,
                double avgWorkerUtility,
                double irSatisfactionRate,
                double maxTruthfulnessRegret,
                double avgTruthfulnessRegret,
                double truthfulnessPassRate,
                boolean incentiveCompatible) {
            this.mechanismName = mechanismName;
            this.winnerCount = winnerCount;
            this.totalPayment = totalPayment;
            this.totalValue = totalValue;
            this.budgetUtilization = budgetUtilization;
            this.budgetFeasible = budgetFeasible;
            this.platformUtility = platformUtility;
            this.totalWorkerUtility = totalWorkerUtility;
            this.avgWorkerUtility = avgWorkerUtility;
            this.irSatisfactionRate = irSatisfactionRate;
            this.maxTruthfulnessRegret = maxTruthfulnessRegret;
            this.avgTruthfulnessRegret = avgTruthfulnessRegret;
            this.truthfulnessPassRate = truthfulnessPassRate;
            this.incentiveCompatible = incentiveCompatible;
        }
    }

    private static final class PrivacyPointRecord {
        final double epsilon;
        final double theoreticalPerturbation;
        final double empiricalPerturbation;
        final double completionRate;
        final double totalTravelDistance;
        final double travelOverheadRatio;

        PrivacyPointRecord(
                double epsilon,
                double theoreticalPerturbation,
                double empiricalPerturbation,
                double completionRate,
                double totalTravelDistance,
                double travelOverheadRatio) {
            this.epsilon = epsilon;
            this.theoreticalPerturbation = theoreticalPerturbation;
            this.empiricalPerturbation = empiricalPerturbation;
            this.completionRate = completionRate;
            this.totalTravelDistance = totalTravelDistance;
            this.travelOverheadRatio = travelOverheadRatio;
        }
    }
}
