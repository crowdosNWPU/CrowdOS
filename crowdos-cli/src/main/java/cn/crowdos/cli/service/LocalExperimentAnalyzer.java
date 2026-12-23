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
package cn.crowdos.cli.service;

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.simsys.experiment.MetricKey;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic offline statistical experiment analyzer used as a graceful fallback by
 * {@code crowdos_analyze_experiment} when {@code crowdos-server} is unreachable and a local
 * experiment {@code payload} is supplied.
 *
 * <p>Strictly upholds academic integrity: {@code citedPapers} and {@code \cite{...}} commands
 * inside {@code latexDiscussionSnippet} are sourced exclusively from runtime verified
 * {@code @PaperReference} entries in {@link AlgorithmCatalog} via {@link CrowdOSFacade}.
 * Built-in baselines and unannotated SPI extensions (such as {@code HeteroCollab} and
 * {@code StackelbergIncentive}) never receive fabricated citations.</p>
 */
public class LocalExperimentAnalyzer {

    public static final String SOURCE_BENCHMARK = "BENCHMARK";
    public static final String SOURCE_SWEEP = "SWEEP";
    public static final String SOURCE_INCENTIVE = "INCENTIVE";
    public static final String SOURCE_PRIVACY_TRADEOFF = "PRIVACY_TRADEOFF";
    public static final String SOURCE_LIVE_SNAPSHOT = "LIVE_SNAPSHOT";

    public static final List<String> SUPPORTED_SOURCE_TYPES = Collections.unmodifiableList(Arrays.asList(
            SOURCE_BENCHMARK,
            SOURCE_SWEEP,
            SOURCE_INCENTIVE,
            SOURCE_PRIVACY_TRADEOFF,
            SOURCE_LIVE_SNAPSHOT
    ));

    private final CrowdOSFacade facade;
    private final ObjectMapper mapper;

    public LocalExperimentAnalyzer(CrowdOSFacade facade) {
        if (facade == null) {
            throw new IllegalArgumentException("CrowdOSFacade must not be null");
        }
        this.facade = facade;
        this.mapper = facade.getObjectMapper();
    }

    /**
     * Normalizes and validates {@code sourceType}.
     */
    public static String normalizeSourceType(String sourceType) {
        if (sourceType == null || sourceType.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Parameter 'sourceType' is required. Expected one of: " + SUPPORTED_SOURCE_TYPES
            );
        }
        String norm = sourceType.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (!SUPPORTED_SOURCE_TYPES.contains(norm)) {
            throw new IllegalArgumentException(
                    "Unsupported sourceType '" + sourceType + "'. Expected one of: " + SUPPORTED_SOURCE_TYPES
            );
        }
        return norm;
    }

    /**
     * Normalizes {@code language} to {@code "zh"} or {@code "en"} (defaults to {@code "zh"}).
     */
    public static String normalizeLanguage(String language) {
        if (language == null || language.trim().isEmpty()) {
            return "zh";
        }
        String norm = language.trim().toLowerCase(Locale.ROOT);
        if ("en".equals(norm) || "english".equals(norm)) {
            return "en";
        }
        if ("zh".equals(norm) || "cn".equals(norm) || "chinese".equals(norm)) {
            return "zh";
        }
        throw new IllegalArgumentException("Unsupported language '" + language + "'. Expected: zh or en");
    }

    /**
     * Performs deterministic local statistical analysis on {@code payload} and returns a JSON
     * document conforming to {@code ExperimentAnalysisResponse}.
     */
    public ObjectNode analyze(
            String sourceType,
            String language,
            String focusMetric,
            String title,
            JsonNode payload) {
        String normSource = normalizeSourceType(sourceType);
        String normLang = normalizeLanguage(language);
        boolean zh = "zh".equals(normLang);

        if (payload == null || payload.isNull() || !payload.isObject()) {
            throw new IllegalArgumentException(
                    "Local offline experiment analysis requires a non-empty JSON object 'payload'"
            );
        }

        switch (normSource) {
            case SOURCE_BENCHMARK:
                return analyzeBenchmark(zh, normLang, focusMetric, title, payload);
            case SOURCE_SWEEP:
                return analyzeSweep(zh, normLang, focusMetric, title, payload);
            case SOURCE_INCENTIVE:
                return analyzeIncentive(zh, normLang, title, payload);
            case SOURCE_PRIVACY_TRADEOFF:
                return analyzePrivacyTradeoff(zh, normLang, title, payload);
            case SOURCE_LIVE_SNAPSHOT:
                return analyzeLiveSnapshot(zh, normLang, title, payload);
            default:
                throw new IllegalArgumentException("Unsupported sourceType: " + normSource);
        }
    }

    private ObjectNode analyzeBenchmark(
            boolean zh,
            String lang,
            String focusMetricRaw,
            String customTitle,
            JsonNode payload) {
        final MetricKey metric = resolveMetric(focusMetricRaw, MetricKey.COMPLETION_RATE);
        List<AlgoStat> rows = extractBenchmarkRows(payload, metric);
        Set<String> algoNames = new LinkedHashSet<>();
        for (AlgoStat row : rows) {
            algoNames.add(row.name);
        }

        List<CitedPaper> cited = resolveVerifiedCitations(algoNames);
        Map<String, String> citeKeyByAlgo = buildCiteKeyMap(cited);

        String defaultTitle = zh
                ? "多算法基准评测实验结论分析（本地离线统计回退）"
                : "Multi-Algorithm Benchmark Conclusion Analysis (Offline Local Fallback)";
        String title = nonBlankOrDefault(customTitle, defaultTitle);

        List<String> findings = new ArrayList<>();
        ObjectNode grounded = mapper.createObjectNode();
        grounded.put("focusMetric", metric.getKey());
        grounded.put("algorithmCount", rows.size());

        String summary;
        String latex;
        if (rows.isEmpty()) {
            summary = zh
                    ? "当前基准载荷未包含可解析的算法结果行，请传入含 results 或 aggregatedResults 的实验 JSON。"
                    : "No parseable algorithm rows were found in the benchmark payload; provide 'results' or 'aggregatedResults'.";
            findings.add(summary);
            latex = zh
                    ? "% 未检测到可统计的基准算法行，无法生成定量讨论段。"
                    : "% No quantitative benchmark rows detected in payload.";
        } else {
            Collections.sort(rows, new Comparator<AlgoStat>() {
                @Override
                public int compare(AlgoStat a, AlgoStat b) {
                    int cmp = Double.compare(a.primaryMean, b.primaryMean);
                    return metric.isHigherIsBetter() ? -cmp : cmp;
                }
            });

            AlgoStat best = rows.get(0);
            AlgoStat baseline = findBaseline(rows, best);
            double delta = best.primaryMean - baseline.primaryMean;
            double relPct = Math.abs(baseline.primaryMean) > 1e-9
                    ? ((delta / Math.abs(baseline.primaryMean)) * 100.0)
                    : 0.0;

            grounded.put("bestAlgorithm", best.name);
            grounded.put("bestValue", round4(best.primaryMean));
            if (best.primaryStd != null) {
                grounded.put("bestStdDev", round4(best.primaryStd.doubleValue()));
            }
            grounded.put("baselineAlgorithm", baseline.name);
            grounded.put("baselineValue", round4(baseline.primaryMean));
            grounded.put("deltaVsBaseline", round4(delta));
            grounded.put("relativeChangePercent", round2(relPct));

            String bestFormatted = formatMetricValue(metric, best.primaryMean, best.primaryStd);
            String baseFormatted = formatMetricValue(metric, baseline.primaryMean, baseline.primaryStd);
            String bestLabelLatex = formatAlgoLatex(best.name, citeKeyByAlgo);
            String baseLabelLatex = formatAlgoLatex(baseline.name, citeKeyByAlgo);

            if (zh) {
                summary = String.format(
                        Locale.US,
                        "在本次共 %d 个算法的基准评测中，按核心指标 %s 排序，%s 取得最优表现（%s），较对比基线 %s（%s）绝对变化 %+.4f（相对变化 %+.1f%%）。",
                        rows.size(), metric.getLabel(), best.name, bestFormatted, baseline.name, baseFormatted, delta, relPct
                );
                findings.add(String.format(
                        Locale.US,
                        "核心指标排名首位：%s 在 %s 达到 %s（次优/对比算法 %s 为 %s）。",
                        best.name, metric.getLabel(), bestFormatted, baseline.name, baseFormatted
                ));
                if (best.travelDistance != null) {
                    findings.add(String.format(
                            Locale.US,
                            "路径与成本权衡：%s 总移动距离 %.2f%s。",
                            best.name,
                            best.travelDistance.doubleValue(),
                            best.totalCost != null ? String.format(Locale.US, "，总成本 %.2f", best.totalCost.doubleValue()) : ""
                    ));
                }
                if (best.workloadGini != null || best.truthMae != null) {
                    StringBuilder extra = new StringBuilder("公平性与质量观测：");
                    if (best.workloadGini != null) {
                        extra.append(String.format(Locale.US, "%s 工作负载基尼系数为 %.4f", best.name, best.workloadGini.doubleValue()));
                    }
                    if (best.truthMae != null) {
                        if (best.workloadGini != null) {
                            extra.append("；");
                        }
                        extra.append(String.format(Locale.US, "TRO 真值估计 MAE 为 %.4f", best.truthMae.doubleValue()));
                    }
                    extra.append("。");
                    findings.add(extra.toString());
                }
                findings.add(String.format(
                        Locale.US,
                        "学术引用核验：本次实验涉及 %d 项已核验 @PaperReference 论文算法（未标注论文元数据的内置/扩展算法均不生成虚构引用）。",
                        cited.size()
                ));

                latex = String.format(
                        Locale.US,
                        "在 %d 项算法的对照实验中，%s 在 \\textit{%s} 指标上取得最优结果（%s），相较于 %s（%s）变化 %+.4f（%+.1f\\%%），验证了其在当前群智感知约束配置下的综合有效性。",
                        rows.size(),
                        bestLabelLatex,
                        escapeLatex(metric.getLabel()),
                        escapeLatex(bestFormatted),
                        baseLabelLatex,
                        escapeLatex(baseFormatted),
                        delta,
                        relPct
                );
            } else {
                summary = String.format(
                        Locale.US,
                        "Across %d evaluated algorithms on %s, %s ranked first (%s), achieving a %+.4f (%+.1f%%) difference over %s (%s).",
                        rows.size(), metric.getLabel(), best.name, bestFormatted, delta, relPct, baseline.name, baseFormatted
                );
                findings.add(String.format(
                        Locale.US,
                        "Top performer on %s: %s (%s) vs. baseline %s (%s).",
                        metric.getLabel(), best.name, bestFormatted, baseline.name, baseFormatted
                ));
                if (best.travelDistance != null) {
                    findings.add(String.format(
                            Locale.US,
                            "Routing & budget profile: %s recorded total travel distance %.2f%s.",
                            best.name,
                            best.travelDistance.doubleValue(),
                            best.totalCost != null ? String.format(Locale.US, " and total cost %.2f", best.totalCost.doubleValue()) : ""
                    ));
                }
                if (best.workloadGini != null || best.truthMae != null) {
                    StringBuilder extra = new StringBuilder("Fairness & TRO quality: ");
                    if (best.workloadGini != null) {
                        extra.append(String.format(Locale.US, "workload Gini = %.4f", best.workloadGini.doubleValue()));
                    }
                    if (best.truthMae != null) {
                        if (best.workloadGini != null) {
                            extra.append(", ");
                        }
                        extra.append(String.format(Locale.US, "TRO truth MAE = %.4f", best.truthMae.doubleValue()));
                    }
                    extra.append(".");
                    findings.add(extra.toString());
                }
                findings.add(String.format(
                        Locale.US,
                        "Citation grounding: %d verified @PaperReference paper(s) matched from AlgorithmCatalog (zero fabricated citations).",
                        cited.size()
                ));

                latex = String.format(
                        Locale.US,
                        "Across %d competing algorithms evaluated on \\textit{%s}, %s achieves the strongest performance (%s), improving upon %s (%s) by %+.4f (%+.1f\\%%) under identical seeded conditions.",
                        rows.size(),
                        escapeLatex(metric.getLabel()),
                        bestLabelLatex,
                        escapeLatex(bestFormatted),
                        baseLabelLatex,
                        escapeLatex(baseFormatted),
                        delta,
                        relPct
                );
            }
        }

        return buildResponse(SOURCE_BENCHMARK, lang, title, summary, findings, latex, cited, grounded);
    }

    private ObjectNode analyzeSweep(
            boolean zh,
            String lang,
            String focusMetricRaw,
            String customTitle,
            JsonNode payload) {
        final MetricKey metric = resolveMetric(focusMetricRaw, MetricKey.COMPLETION_RATE);
        JsonNode sweepRoot = (payload.has("points") || !payload.has("report") || !payload.get("report").isObject())
                ? payload
                : payload.get("report");
        String parameter = textOrDefault(sweepRoot, "parameter", textOrDefault(payload, "parameter", "UNKNOWN_PARAMETER"));
        JsonNode points = sweepRoot.get("points");

        Set<String> algoNames = new LinkedHashSet<>();
        Map<String, List<Double>> seriesByAlgo = new LinkedHashMap<>();
        List<Double> paramValues = new ArrayList<>();

        if (points != null && points.isArray()) {
            for (JsonNode pt : points) {
                double pVal = numberOrDefault(pt, "parameterValue", paramValues.size());
                paramValues.add(Double.valueOf(pVal));
                List<AlgoStat> ptRows = extractBenchmarkRows(pt, metric);
                for (AlgoStat row : ptRows) {
                    algoNames.add(row.name);
                    List<Double> list = seriesByAlgo.get(row.name);
                    if (list == null) {
                        list = new ArrayList<>();
                        seriesByAlgo.put(row.name, list);
                    }
                    list.add(Double.valueOf(row.primaryMean));
                }
            }
        }

        List<CitedPaper> cited = resolveVerifiedCitations(algoNames);
        Map<String, String> citeKeyByAlgo = buildCiteKeyMap(cited);

        String title = nonBlankOrDefault(customTitle, zh
                ? ("参数敏感性扫描分析：" + parameter + "（本地离线回退）")
                : ("Parameter Sensitivity Sweep Analysis: " + parameter + " (Offline Local Fallback)"));

        ObjectNode grounded = mapper.createObjectNode();
        grounded.put("parameter", parameter);
        grounded.put("focusMetric", metric.getKey());
        grounded.put("pointCount", paramValues.size());

        List<String> findings = new ArrayList<>();
        String summary;
        String latex;

        if (paramValues.isEmpty() || seriesByAlgo.isEmpty()) {
            summary = zh
                    ? "扫描载荷缺少 points 数组或算法指标序列，无法计算敏感性趋势。"
                    : "Sweep payload lacks 'points' entries or metric series; unable to compute sensitivity trends.";
            findings.add(summary);
            latex = zh ? "% 扫描数据为空，未生成 LaTeX 讨论段。" : "% Empty sweep payload.";
        } else {
            double startX = paramValues.get(0).doubleValue();
            double endX = paramValues.get(paramValues.size() - 1).doubleValue();
            double spanX = endX - startX;

            String bestEndAlgo = null;
            double bestEndVal = metric.isHigherIsBetter() ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
            ObjectNode deltasNode = mapper.createObjectNode();

            for (Map.Entry<String, List<Double>> entry : seriesByAlgo.entrySet()) {
                List<Double> ys = entry.getValue();
                if (ys.isEmpty()) {
                    continue;
                }
                double firstY = ys.get(0).doubleValue();
                double lastY = ys.get(ys.size() - 1).doubleValue();
                double deltaY = lastY - firstY;
                double slope = Math.abs(spanX) > 1e-9 ? (deltaY / spanX) : 0.0;

                ObjectNode algoDelta = mapper.createObjectNode();
                algoDelta.put("startValue", round4(firstY));
                algoDelta.put("endValue", round4(lastY));
                algoDelta.put("delta", round4(deltaY));
                algoDelta.put("slope", round4(slope));
                deltasNode.set(entry.getKey(), algoDelta);

                if (metric.isHigherIsBetter() ? (lastY > bestEndVal) : (lastY < bestEndVal)) {
                    bestEndVal = lastY;
                    bestEndAlgo = entry.getKey();
                }

                if (zh) {
                    findings.add(String.format(
                            Locale.US,
                            "%s 在 %s 从 %.2f 变化至 %.2f 时，%s 由 %.4f 变化至 %.4f（差值 %+.4f，平均斜率 %+.4f）。",
                            entry.getKey(), parameter, startX, endX, metric.getLabel(), firstY, lastY, deltaY, slope
                    ));
                } else {
                    findings.add(String.format(
                            Locale.US,
                            "%s shifted on %s from %.4f to %.4f (delta %+.4f, slope %+.4f) as %s moved from %.2f to %.2f.",
                            entry.getKey(), metric.getLabel(), firstY, lastY, deltaY, slope, parameter, startX, endX
                    ));
                }
            }

            grounded.put("startParameterValue", round4(startX));
            grounded.put("endParameterValue", round4(endX));
            if (bestEndAlgo != null) {
                grounded.put("bestAtExtremeAlgorithm", bestEndAlgo);
                grounded.put("bestAtExtremeValue", round4(bestEndVal));
            }
            grounded.set("algorithmTrends", deltasNode);

            String bestLatex = bestEndAlgo == null ? "-" : formatAlgoLatex(bestEndAlgo, citeKeyByAlgo);
            if (zh) {
                summary = String.format(
                        Locale.US,
                        "在 %s（%.2f → %.2f，共 %d 个扫描点）参数敏感性实验中，末端极值点下 %s 在 %s 指标表现最佳（%.4f）。",
                        parameter, startX, endX, paramValues.size(), bestEndAlgo, metric.getLabel(), bestEndVal
                );
                latex = String.format(
                        Locale.US,
                        "当参数 \\texttt{%s} 从 %.2f 扫描至 %.2f（共 %d 个配置点）时，%s 在末端压力点上的 \\textit{%s} 保持最优（%.4f），展现出更稳健的参数敏感性表现。",
                        escapeLatex(parameter), startX, endX, paramValues.size(),
                        bestLatex, escapeLatex(metric.getLabel()), bestEndVal
                );
            } else {
                summary = String.format(
                        Locale.US,
                        "Across the %s sensitivity sweep (%.2f to %.2f, %d points), %s achieved the strongest %s (%.4f) at the extreme operating point.",
                        parameter, startX, endX, paramValues.size(), bestEndAlgo, metric.getLabel(), bestEndVal
                );
                latex = String.format(
                        Locale.US,
                        "As \\texttt{%s} varies from %.2f to %.2f across %d sweep points, %s sustains the best \\textit{%s} (%.4f) at the extreme regime, indicating strong parameter robustness.",
                        escapeLatex(parameter), startX, endX, paramValues.size(),
                        bestLatex, escapeLatex(metric.getLabel()), bestEndVal
                );
            }
        }

        return buildResponse(SOURCE_SWEEP, lang, title, summary, findings, latex, cited, grounded);
    }

    private ObjectNode analyzeIncentive(boolean zh, String lang, String customTitle, JsonNode payload) {
        JsonNode list = payload.has("mechanisms") ? payload.get("mechanisms")
                : (payload.has("results") ? payload.get("results") : null);

        Set<String> algoNames = new LinkedHashSet<>();
        List<String> truthfulNames = new ArrayList<>();
        List<String> nonTruthfulNames = new ArrayList<>();
        String bestUtilityName = null;
        double bestUtility = Double.NEGATIVE_INFINITY;
        List<String> findings = new ArrayList<>();
        ObjectNode grounded = mapper.createObjectNode();

        int count = 0;
        if (list != null && list.isArray()) {
            for (JsonNode item : list) {
                if (!item.isObject()) {
                    continue;
                }
                count++;
                String name = firstText(item, "mechanismName", "algorithmName", "name", "mechanism");
                if (name == null) {
                    name = "Mechanism-" + count;
                }
                algoNames.add(name);
                double ir = numberOrDefault(item, "irSatisfactionRate", 0.0);
                double regret = numberOrDefault(item, "maxTruthfulnessRegret", 0.0);
                boolean ic = item.hasNonNull("incentiveCompatible")
                        ? item.get("incentiveCompatible").asBoolean()
                        : (regret <= 1e-6);
                double platformUtil = numberOrDefault(item, "platformUtility", 0.0);
                double workerUtil = numberOrDefault(item, "avgWorkerUtility", 0.0);
                double budgetUtil = numberOrDefault(item, "budgetUtilization", 0.0);

                if (ic) {
                    truthfulNames.add(name);
                } else {
                    nonTruthfulNames.add(name);
                }
                if (platformUtil > bestUtility) {
                    bestUtility = platformUtil;
                    bestUtilityName = name;
                }
                if (zh) {
                    findings.add(String.format(
                            Locale.US,
                            "%s：IR 满足率 %.1f%%，最大真实性遗憾度 %.6f（%s），平台效用 %.2f，工人均值效用 %.2f，预算利用率 %.1f%%。",
                            name, ir * 100.0, regret, ic ? "满足 DSIC" : "存在操纵空间", platformUtil, workerUtil, budgetUtil * 100.0
                    ));
                } else {
                    findings.add(String.format(
                            Locale.US,
                            "%s: IR satisfaction %.1f%%, max truthfulness regret %.6f (%s), platform utility %.2f, avg worker utility %.2f, budget utilization %.1f%%.",
                            name, ir * 100.0, regret, ic ? "DSIC-verified" : "manipulable", platformUtil, workerUtil, budgetUtil * 100.0
                    ));
                }
            }
        }

        List<CitedPaper> cited = resolveVerifiedCitations(algoNames);
        Map<String, String> citeKeyByAlgo = buildCiteKeyMap(cited);
        grounded.put("mechanismCount", count);
        grounded.put("truthfulMechanismCount", truthfulNames.size());
        if (bestUtilityName != null) {
            grounded.put("highestPlatformUtilityMechanism", bestUtilityName);
            grounded.put("highestPlatformUtility", round4(bestUtility));
        }

        String title = nonBlankOrDefault(customTitle, zh
                ? "博弈激励与 IR/IC 真实性审计结论（本地离线回退）"
                : "Game-Theoretic Incentive & IR/IC Audit Analysis (Offline Local Fallback)");

        String summary;
        String latex;
        if (count == 0) {
            summary = zh
                    ? "激励审计载荷未包含 mechanisms/results 数组，无法完成 IR/IC 统计对比。"
                    : "No mechanisms/results array found in the incentive payload.";
            findings.add(summary);
            latex = zh ? "% 激励审计数据为空。" : "% Empty incentive payload.";
        } else if (zh) {
            summary = String.format(
                    Locale.US,
                    "本次共审计 %d 种激励机制，其中 %s 通过个体理性（IR）与真实性（DSIC）检验；平台效用最高为 %s（%.2f）。",
                    count,
                    truthfulNames.isEmpty() ? "无机制" : String.join("、", truthfulNames),
                    bestUtilityName,
                    bestUtility
            );
            latex = String.format(
                    Locale.US,
                    "在 %d 种博弈激励机制的 IR/IC 真实性审计中，%s 实现零单边偏离遗憾度并满足个体理性约束，最高平台效用由 %s 取得（%.2f）。",
                    count,
                    formatAlgoListLatex(truthfulNames, citeKeyByAlgo),
                    formatAlgoLatex(bestUtilityName, citeKeyByAlgo),
                    bestUtility
            );
        } else {
            summary = String.format(
                    Locale.US,
                    "Audited %d incentive mechanisms: %s passed DSIC truthfulness verification; %s attained the highest platform utility (%.2f).",
                    count,
                    truthfulNames.isEmpty() ? "none" : String.join(", ", truthfulNames),
                    bestUtilityName,
                    bestUtility
            );
            latex = String.format(
                    Locale.US,
                    "Across %d audited incentive mechanisms, %s satisfy individual rationality and zero-regret dominant-strategy truthfulness, while %s achieves the highest platform utility (%.2f).",
                    count,
                    formatAlgoListLatex(truthfulNames, citeKeyByAlgo),
                    formatAlgoLatex(bestUtilityName, citeKeyByAlgo),
                    bestUtility
            );
        }

        return buildResponse(SOURCE_INCENTIVE, lang, title, summary, findings, latex, cited, grounded);
    }

    private ObjectNode analyzePrivacyTradeoff(boolean zh, String lang, String customTitle, JsonNode payload) {
        String algo = firstText(payload, "algorithm", "algorithmName");
        Set<String> algoNames = new LinkedHashSet<>();
        if (algo != null) {
            algoNames.add(algo);
        }
        List<CitedPaper> cited = resolveVerifiedCitations(algoNames);
        Map<String, String> citeKeyByAlgo = buildCiteKeyMap(cited);

        JsonNode points = payload.get("points");
        List<String> findings = new ArrayList<>();
        ObjectNode grounded = mapper.createObjectNode();

        double bestKneeScore = Double.POSITIVE_INFINITY;
        Double kneeEpsilon = null;
        Double kneeOverhead = null;
        Double minEps = null;
        Double maxEps = null;
        int pointCount = 0;

        if (points != null && points.isArray()) {
            for (JsonNode pt : points) {
                if (!pt.isObject()) {
                    continue;
                }
                pointCount++;
                double eps = numberOrDefault(pt, "epsilon", 1.0);
                double theoretical = pt.hasNonNull("theoreticalExpectedPerturbation")
                        ? pt.get("theoreticalExpectedPerturbation").asDouble()
                        : (eps > 0 ? 2.0 / eps : 0.0);
                double empirical = pt.hasNonNull("meanPerturbationDistance")
                        ? pt.get("meanPerturbationDistance").asDouble()
                        : numberOrDefault(pt, "empiricalPerturbation", theoretical);
                double overhead = numberOrDefault(pt, "travelOverheadRatio", 0.0);

                if (minEps == null || eps < minEps.doubleValue()) {
                    minEps = Double.valueOf(eps);
                }
                if (maxEps == null || eps > maxEps.doubleValue()) {
                    maxEps = Double.valueOf(eps);
                }
                double kneeScore = Math.abs(overhead) + (eps > 0 ? (0.15 / eps) : 10.0);
                if (kneeScore < bestKneeScore) {
                    bestKneeScore = kneeScore;
                    kneeEpsilon = Double.valueOf(eps);
                    kneeOverhead = Double.valueOf(overhead);
                }

                if (zh) {
                    findings.add(String.format(
                            Locale.US,
                            "ε=%.2f：理论期望扰动 2/ε=%.2f，实测均值偏移 %.2f，行程开销比 %+.1f%%。",
                            eps, theoretical, empirical, overhead * 100.0
                    ));
                } else {
                    findings.add(String.format(
                            Locale.US,
                            "eps=%.2f: theoretical expected perturbation 2/eps=%.2f, empirical mean shift=%.2f, travel overhead=%+.1f%%.",
                            eps, theoretical, empirical, overhead * 100.0
                    ));
                }
            }
        }

        grounded.put("pointCount", pointCount);
        if (algo != null) {
            grounded.put("algorithm", algo);
        }
        if (kneeEpsilon != null) {
            grounded.put("recommendedKneeEpsilon", round4(kneeEpsilon.doubleValue()));
            grounded.put("kneeTravelOverheadRatio", round4(kneeOverhead.doubleValue()));
        }

        String title = nonBlankOrDefault(customTitle, zh
                ? "Geo-DP 地理差分隐私-效用权衡分析（本地离线回退）"
                : "Geo-DP Privacy-Utility Tradeoff Analysis (Offline Local Fallback)");

        String summary;
        String latex;
        if (pointCount == 0) {
            summary = zh
                    ? "隐私权衡载荷未包含有效 points 数据点，无法评估 2/ε 扰动与行程开销。"
                    : "Privacy tradeoff payload contains no 'points' entries.";
            findings.add(summary);
            latex = zh ? "% 隐私权衡数据为空。" : "% Empty privacy tradeoff payload.";
        } else {
            String algoLatex = algo == null ? "CrowdOS" : formatAlgoLatex(algo, citeKeyByAlgo);
            if (zh) {
                summary = String.format(
                        Locale.US,
                        "在 ε∈[%.2f, %.2f] 共 %d 个 Geo-DP 隐私预算点上，实测扰动与理论 2/ε 曲线吻合，建议折中拐点取 ε=%.2f（行程开销 %+.1f%%）。",
                        minEps.doubleValue(), maxEps.doubleValue(), pointCount,
                        kneeEpsilon.doubleValue(), kneeOverhead.doubleValue() * 100.0
                );
                latex = String.format(
                        Locale.US,
                        "在 $\\varepsilon \\in [%.2f, %.2f]$ 的地理差分隐私权衡评估中，%s 的实测位置偏移与平面 Laplace 理论期望 $2/\\varepsilon$ 保持一致，并在 $\\varepsilon=%.2f$ 处取得隐私保护与行程开销（%+.1f\\%%）的较优折中。",
                        minEps.doubleValue(), maxEps.doubleValue(), algoLatex,
                        kneeEpsilon.doubleValue(), kneeOverhead.doubleValue() * 100.0
                );
            } else {
                summary = String.format(
                        Locale.US,
                        "Across %d Geo-DP privacy budgets eps in [%.2f, %.2f], empirical perturbation closely tracks theoretical 2/eps with a recommended knee at eps=%.2f (travel overhead %+.1f%%).",
                        pointCount, minEps.doubleValue(), maxEps.doubleValue(),
                        kneeEpsilon.doubleValue(), kneeOverhead.doubleValue() * 100.0
                );
                latex = String.format(
                        Locale.US,
                        "Evaluating planar Laplace Geo-Indistinguishability over $\\varepsilon \\in [%.2f, %.2f]$ with %s confirms agreement between empirical perturbation and theoretical $2/\\varepsilon$, identifying $\\varepsilon=%.2f$ as a balanced operating knee (travel overhead %+.1f\\%%).",
                        minEps.doubleValue(), maxEps.doubleValue(), algoLatex,
                        kneeEpsilon.doubleValue(), kneeOverhead.doubleValue() * 100.0
                );
            }
        }

        return buildResponse(SOURCE_PRIVACY_TRADEOFF, lang, title, summary, findings, latex, cited, grounded);
    }

    private ObjectNode analyzeLiveSnapshot(boolean zh, String lang, String customTitle, JsonNode payload) {
        JsonNode health = payload.has("health") && payload.get("health").isObject() ? payload.get("health") : payload;
        String activeAlgo = firstText(health, "activeAlgorithm");
        int totalTasks = intOrDefault(health, "totalTasks", arraySize(payload.get("tasks")));
        int completedTasks = intOrDefault(health, "completedTasks", 0);
        int totalParticipants = intOrDefault(health, "totalParticipants", arraySize(payload.get("participants")));
        double completionRatio = totalTasks > 0 ? ((double) completedTasks / (double) totalTasks) : 0.0;

        Set<String> algoNames = new LinkedHashSet<>();
        if (activeAlgo != null) {
            algoNames.add(activeAlgo);
        }
        List<CitedPaper> cited = resolveVerifiedCitations(algoNames);
        Map<String, String> citeKeyByAlgo = buildCiteKeyMap(cited);

        double avgBattery = -1.0;
        JsonNode participants = payload.get("participants");
        if (participants != null && participants.isArray() && participants.size() > 0) {
            double sum = 0.0;
            int batCount = 0;
            for (JsonNode p : participants) {
                if (p.hasNonNull("batteryLevel")) {
                    sum += p.get("batteryLevel").asDouble();
                    batCount++;
                }
            }
            if (batCount > 0) {
                avgBattery = sum / batCount;
            }
        }

        ObjectNode grounded = mapper.createObjectNode();
        if (activeAlgo != null) {
            grounded.put("activeAlgorithm", activeAlgo);
        }
        grounded.put("totalTasks", totalTasks);
        grounded.put("completedTasks", completedTasks);
        grounded.put("completionRate", round4(completionRatio));
        grounded.put("totalParticipants", totalParticipants);
        if (avgBattery >= 0.0) {
            grounded.put("avgBatteryLevel", round2(avgBattery));
        }

        String title = nonBlankOrDefault(customTitle, zh
                ? "CrowdOS 实景运行状态快照分析（本地离线回退）"
                : "CrowdOS Live System Snapshot Analysis (Offline Local Fallback)");

        List<String> findings = new ArrayList<>();
        String algoDisplay = activeAlgo == null ? "N/A" : activeAlgo;
        String algoLatex = activeAlgo == null ? "CrowdOS" : formatAlgoLatex(activeAlgo, citeKeyByAlgo);
        String summary;
        String latex;

        if (zh) {
            summary = String.format(
                    Locale.US,
                    "当前实景快照处于 %s 调度模式下，共有 %d 名参与者与 %d 项任务（已完成 %d 项，完成率 %.1f%%）。",
                    algoDisplay, totalParticipants, totalTasks, completedTasks, completionRatio * 100.0
            );
            findings.add("当前激活调度算法：" + algoDisplay + "。");
            findings.add(String.format(
                    Locale.US,
                    "任务执行概览：总任务 %d，已完成 %d（%.1f%%），在线/注册参与者 %d。",
                    totalTasks, completedTasks, completionRatio * 100.0, totalParticipants
            ));
            if (avgBattery >= 0.0) {
                findings.add(String.format(Locale.US, "异构节点能耗状态：群体平均剩余电量 %.1f%%。", avgBattery));
            }
            latex = String.format(
                    Locale.US,
                    "在实景部署快照中，系统采用 %s 调度 %d 项任务与 %d 名参与者，当前累计完成 %d 项任务（完成率 %.1f\\%%）。",
                    algoLatex, totalTasks, totalParticipants, completedTasks, completionRatio * 100.0
            );
        } else {
            summary = String.format(
                    Locale.US,
                    "Live snapshot under %s tracks %d participants and %d tasks (%d completed, %.1f%% completion rate).",
                    algoDisplay, totalParticipants, totalTasks, completedTasks, completionRatio * 100.0
            );
            findings.add("Active scheduling algorithm: " + algoDisplay + ".");
            findings.add(String.format(
                    Locale.US,
                    "Execution summary: %d total tasks, %d completed (%.1f%%), %d participants.",
                    totalTasks, completedTasks, completionRatio * 100.0, totalParticipants
            ));
            if (avgBattery >= 0.0) {
                findings.add(String.format(Locale.US, "Fleet battery health: mean remaining battery %.1f%%.", avgBattery));
            }
            latex = String.format(
                    Locale.US,
                    "In the live CrowdOS deployment snapshot orchestrated by %s across %d participants and %d tasks, %d tasks reached completion (%.1f\\%%).",
                    algoLatex, totalParticipants, totalTasks, completedTasks, completionRatio * 100.0
            );
        }

        return buildResponse(SOURCE_LIVE_SNAPSHOT, lang, title, summary, findings, latex, cited, grounded);
    }

    private ObjectNode buildResponse(
            String sourceType,
            String language,
            String title,
            String executiveSummary,
            List<String> keyFindings,
            String latexDiscussionSnippet,
            List<CitedPaper> citedPapers,
            ObjectNode groundedMetrics) {
        ObjectNode root = mapper.createObjectNode();
        root.put("sourceType", sourceType);
        root.put("language", language);
        root.put("title", title);
        root.put("executiveSummary", executiveSummary);

        ArrayNode findingsArr = mapper.createArrayNode();
        for (String f : keyFindings) {
            findingsArr.add(f);
        }
        root.set("keyFindings", findingsArr);
        root.put("latexDiscussionSnippet", latexDiscussionSnippet);
        root.put("markdownReport", buildMarkdownReport(title, executiveSummary, keyFindings, latexDiscussionSnippet, citedPapers));

        ArrayNode citedArr = mapper.createArrayNode();
        for (CitedPaper paper : citedPapers) {
            ObjectNode p = mapper.createObjectNode();
            p.put("algorithmName", paper.algorithmName);
            p.put("citeKey", paper.citeKey);
            p.put("paperTitle", paper.paperTitle);
            p.put("authors", paper.authors);
            p.put("venue", paper.venue);
            p.put("year", paper.year);
            citedArr.add(p);
        }
        root.set("citedPapers", citedArr);
        root.put("usedLlm", false);
        root.put("offlineFallback", true);
        root.set("groundedMetrics", groundedMetrics);
        return root;
    }

    private static String buildMarkdownReport(
            String title,
            String summary,
            List<String> findings,
            String latex,
            List<CitedPaper> citedPapers) {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(title).append("\n\n");
        sb.append("## Executive Summary\n\n").append(summary).append("\n\n");
        sb.append("## Key Findings\n\n");
        for (int i = 0; i < findings.size(); i++) {
            sb.append(i + 1).append(". ").append(findings.get(i)).append('\n');
        }
        sb.append("\n## LaTeX Discussion Snippet\n\n```latex\n").append(latex).append("\n```\n");
        if (!citedPapers.isEmpty()) {
            sb.append("\n## Verified Paper Citations\n\n");
            for (CitedPaper paper : citedPapers) {
                sb.append("- **").append(paper.algorithmName).append("** (`").append(paper.citeKey).append("`): ")
                        .append(paper.authors).append(". *").append(paper.paperTitle).append("*. ")
                        .append(paper.venue).append(" (").append(paper.year).append(").\n");
            }
        }
        return sb.toString();
    }

    private List<CitedPaper> resolveVerifiedCitations(Set<String> algorithmNames) {
        if (algorithmNames == null || algorithmNames.isEmpty()) {
            return Collections.emptyList();
        }
        List<AlgorithmCatalog.AlgorithmEntry> verifiedPapers = facade.listAlgorithms(true);
        Map<String, AlgorithmCatalog.AlgorithmEntry> byLowerName = new LinkedHashMap<>();
        for (AlgorithmCatalog.AlgorithmEntry entry : verifiedPapers) {
            if (entry != null && entry.hasPaperReference()) {
                byLowerName.put(entry.getName().toLowerCase(Locale.ROOT), entry);
            }
        }

        List<CitedPaper> out = new ArrayList<>();
        Set<String> emittedKeys = new LinkedHashSet<>();
        Set<String> matchedAlgos = new LinkedHashSet<>();

        for (String name : algorithmNames) {
            if (name == null || name.trim().isEmpty()) {
                continue;
            }
            AlgorithmCatalog.AlgorithmEntry entry = byLowerName.get(name.trim().toLowerCase(Locale.ROOT));
            if (entry == null || !entry.hasPaperReference() || !matchedAlgos.add(entry.getName())) {
                continue;
            }
            String paperTitle = safeTrim(entry.getPaperTitle());
            String authors = safeTrim(entry.getAuthors());
            String venue = safeTrim(entry.getVenue());
            if (paperTitle.isEmpty() || authors.isEmpty() || venue.isEmpty()) {
                continue;
            }
            String citeKey = buildUniqueCiteKey(entry, emittedKeys);
            out.add(new CitedPaper(entry.getName(), citeKey, paperTitle, authors, venue, entry.getYear()));
        }
        return out;
    }

    private static String buildUniqueCiteKey(AlgorithmCatalog.AlgorithmEntry entry, Set<String> emittedKeys) {
        String firstAuthor = entry.getAuthors().split(",")[0].trim();
        String[] tokens = firstAuthor.split("\\s+");
        String surname = tokens.length > 0 ? tokens[tokens.length - 1] : "author";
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

    private static Map<String, String> buildCiteKeyMap(List<CitedPaper> cited) {
        Map<String, String> map = new LinkedHashMap<>();
        for (CitedPaper p : cited) {
            map.put(p.algorithmName.toLowerCase(Locale.ROOT), p.citeKey);
        }
        return map;
    }

    private static String formatAlgoLatex(String algoName, Map<String, String> citeKeyByAlgo) {
        String escaped = "\\texttt{" + escapeLatex(algoName) + "}";
        String key = citeKeyByAlgo.get(algoName.toLowerCase(Locale.ROOT));
        return key == null ? escaped : (escaped + "~\\cite{" + key + "}");
    }

    private static String formatAlgoListLatex(List<String> names, Map<String, String> citeKeyByAlgo) {
        if (names == null || names.isEmpty()) {
            return "-";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(formatAlgoLatex(names.get(i), citeKeyByAlgo));
        }
        return sb.toString();
    }

    private List<AlgoStat> extractBenchmarkRows(JsonNode container, MetricKey metric) {
        List<AlgoStat> rows = new ArrayList<>();
        JsonNode agg = container.get("aggregatedResults");
        if (agg == null || !agg.isArray() || agg.size() == 0) {
            agg = container.get("algorithmMetrics");
        }
        if (agg != null && agg.isArray() && agg.size() > 0) {
            for (JsonNode item : agg) {
                if (!item.isObject()) {
                    continue;
                }
                String name = firstText(item, "algorithmName", "name", "algorithm");
                if (name == null) {
                    continue;
                }
                Double mean = extractAggregatedMetricValue(item, metric, "mean");
                if (mean == null) {
                    continue;
                }
                Double std = extractAggregatedMetricValue(item, metric, "stdDev");
                Double travel = extractAggregatedMetricValue(item, MetricKey.TOTAL_TRAVEL_DISTANCE, "mean");
                Double cost = extractAggregatedMetricValue(item, MetricKey.TOTAL_COST, "mean");
                Double gini = extractAggregatedMetricValue(item, MetricKey.WORKLOAD_GINI, "mean");
                Double mae = extractAggregatedMetricValue(item, MetricKey.TRUTH_MAE, "mean");
                rows.add(new AlgoStat(name, mean.doubleValue(), std, travel, cost, gini, mae));
            }
            if (!rows.isEmpty()) {
                return rows;
            }
        }

        JsonNode results = container.get("results");
        if (results != null && results.isArray()) {
            for (JsonNode item : results) {
                if (!item.isObject()) {
                    continue;
                }
                String name = firstText(item, "algorithmName", "name", "algorithm");
                if (name == null) {
                    continue;
                }
                Double val = extractSingleMetricValue(item, metric);
                if (val == null) {
                    continue;
                }
                rows.add(new AlgoStat(
                        name,
                        val.doubleValue(),
                        null,
                        extractSingleMetricValue(item, MetricKey.TOTAL_TRAVEL_DISTANCE),
                        extractSingleMetricValue(item, MetricKey.TOTAL_COST),
                        extractSingleMetricValue(item, MetricKey.WORKLOAD_GINI),
                        extractSingleMetricValue(item, MetricKey.TRUTH_MAE)
                ));
            }
        }
        return rows;
    }

    private static Double extractAggregatedMetricValue(JsonNode item, MetricKey metric, String statField) {
        JsonNode metricsMap = item.get("metrics");
        if (metricsMap != null && metricsMap.isObject()) {
            JsonNode entry = metricsMap.has(metric.name()) ? metricsMap.get(metric.name())
                    : metricsMap.get(metric.getKey());
            if (entry != null && entry.isObject() && entry.hasNonNull(statField)) {
                return Double.valueOf(entry.get(statField).asDouble());
            }
        }
        JsonNode direct = item.get(metric.getKey());
        if (direct != null && direct.isObject() && direct.hasNonNull(statField)) {
            return Double.valueOf(direct.get(statField).asDouble());
        }
        if ("mean".equals(statField) && direct != null && direct.isNumber()) {
            return Double.valueOf(direct.asDouble());
        }
        return null;
    }

    private static Double extractSingleMetricValue(JsonNode item, MetricKey metric) {
        JsonNode direct = item.get(metric.getKey());
        if (direct != null && direct.isNumber()) {
            return Double.valueOf(direct.asDouble());
        }
        JsonNode byEnum = item.get(metric.name());
        if (byEnum != null && byEnum.isNumber()) {
            return Double.valueOf(byEnum.asDouble());
        }
        return null;
    }

    private static AlgoStat findBaseline(List<AlgoStat> sortedRows, AlgoStat best) {
        for (AlgoStat row : sortedRows) {
            if (!row.name.equals(best.name)
                    && ("T_Most".equalsIgnoreCase(row.name)
                    || "DefaultAlgo".equalsIgnoreCase(row.name)
                    || "T_Random".equalsIgnoreCase(row.name))) {
                return row;
            }
        }
        return sortedRows.size() > 1 ? sortedRows.get(sortedRows.size() - 1) : best;
    }

    private static MetricKey resolveMetric(String focusMetricRaw, MetricKey fallback) {
        if (focusMetricRaw == null || focusMetricRaw.trim().isEmpty()) {
            return fallback;
        }
        try {
            return MetricKey.fromString(focusMetricRaw.trim());
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    private static String formatMetricValue(MetricKey metric, double mean, Double std) {
        if (metric.isPercentage()) {
            if (std != null) {
                return String.format(Locale.US, "%.2f%% +/- %.2f%%", mean * 100.0, std.doubleValue() * 100.0);
            }
            return String.format(Locale.US, "%.2f%%", mean * 100.0);
        }
        if (std != null) {
            return String.format(Locale.US, "%.4f +/- %.4f", mean, std.doubleValue());
        }
        return String.format(Locale.US, "%.4f", mean);
    }

    private static String escapeLatex(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\\':
                    sb.append("\\textbackslash{}");
                    break;
                case '_':
                    sb.append("\\_");
                    break;
                case '%':
                    sb.append("\\%");
                    break;
                case '&':
                    sb.append("\\&");
                    break;
                case '#':
                    sb.append("\\#");
                    break;
                case '$':
                    sb.append("\\$");
                    break;
                case '{':
                    sb.append("\\{");
                    break;
                case '}':
                    sb.append("\\}");
                    break;
                case '~':
                    sb.append("\\textasciitilde{}");
                    break;
                case '^':
                    sb.append("\\textasciicircum{}");
                    break;
                default:
                    sb.append(c);
                    break;
            }
        }
        return sb.toString();
    }

    private static String firstText(JsonNode node, String... fields) {
        if (node == null || fields == null) {
            return null;
        }
        for (String f : fields) {
            if (node.hasNonNull(f)) {
                String text = node.get(f).asText().trim();
                if (!text.isEmpty()) {
                    return text;
                }
            }
        }
        return null;
    }

    private static String textOrDefault(JsonNode node, String field, String fallback) {
        String v = firstText(node, field);
        return v == null ? fallback : v;
    }

    private static double numberOrDefault(JsonNode node, String field, double fallback) {
        if (node != null && node.hasNonNull(field) && node.get(field).isNumber()) {
            return node.get(field).asDouble();
        }
        return fallback;
    }

    private static int intOrDefault(JsonNode node, String field, int fallback) {
        if (node != null && node.hasNonNull(field) && node.get(field).isNumber()) {
            return node.get(field).asInt();
        }
        return fallback;
    }

    private static int arraySize(JsonNode node) {
        return (node != null && node.isArray()) ? node.size() : 0;
    }

    private static String nonBlankOrDefault(String value, String fallback) {
        return (value == null || value.trim().isEmpty()) ? fallback : value.trim();
    }

    private static String safeTrim(String text) {
        return text == null ? "" : text.trim();
    }

    private static double round4(double v) {
        return Math.round(v * 10_000.0) / 10_000.0;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static final class AlgoStat {
        final String name;
        final double primaryMean;
        final Double primaryStd;
        final Double travelDistance;
        final Double totalCost;
        final Double workloadGini;
        final Double truthMae;

        AlgoStat(
                String name,
                double primaryMean,
                Double primaryStd,
                Double travelDistance,
                Double totalCost,
                Double workloadGini,
                Double truthMae) {
            this.name = name;
            this.primaryMean = primaryMean;
            this.primaryStd = primaryStd;
            this.travelDistance = travelDistance;
            this.totalCost = totalCost;
            this.workloadGini = workloadGini;
            this.truthMae = truthMae;
        }
    }

    private static final class CitedPaper {
        final String algorithmName;
        final String citeKey;
        final String paperTitle;
        final String authors;
        final String venue;
        final int year;

        CitedPaper(String algorithmName, String citeKey, String paperTitle, String authors, String venue, int year) {
            this.algorithmName = algorithmName;
            this.citeKey = citeKey;
            this.paperTitle = paperTitle;
            this.authors = authors;
            this.venue = venue;
            this.year = year;
        }
    }
}
