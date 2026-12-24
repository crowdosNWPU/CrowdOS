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
package cn.crowdos.simsys.experiment;

import cn.crowdos.simsys.engine.SimulationResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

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
 * Pure-JDK statistical significance engine for multi-seed CrowdOS benchmark comparisons,
 * with zero external statistical library dependencies.
 *
 * <p>Implements:</p>
 * <ul>
 *   <li>Paired two-sided Student's t-test with exact two-sided p-value computed via the
 *       regularized incomplete beta function {@code I_{df/(df+t^2)}(df/2, 1/2)} using
 *       modified Lentz continued fractions and Lanczos log-gamma approximation.</li>
 *   <li>Paired two-sided Wilcoxon signed-rank test with average-rank tie handling, using
 *       exact enumeration over all {@code 2^m} sign combinations for {@code m <= 16} non-zero
 *       differences and continuity-corrected tie-adjusted normal approximation for {@code m > 16}.</li>
 *   <li>Paired Cohen's d effect size and exact Student-t 95% confidence interval via bisection.</li>
 *   <li>Publication-ready Markdown table and Jackson JSON formatters.</li>
 * </ul>
 */
public final class StatisticalSignificanceAnalyzer {

    public static final String DEFAULT_BASELINE = "T_Most";

    private static final double EPSILON = 1e-12;
    private static final int WILCOXON_EXACT_THRESHOLD = 16;
    private static final int BETA_CF_MAX_ITER = 200;
    private static final double BETA_CF_EPS = 1e-14;
    private static final double FP_MIN = 1e-300;
    private static final double SQRT_PI = Math.sqrt(Math.PI);
    private static final double SQRT_2 = Math.sqrt(2.0);

    private static final double LANCZOS_G = 7.0;
    private static final double[] LANCZOS_P = {
            0.99999999999980993,
            676.5203681218851,
            -1259.1392167224028,
            771.32342877765313,
            -176.61502916214059,
            12.507343278686905,
            -0.13857109526572012,
            9.9843695780195716e-6,
            1.5056327351493116e-7
    };

    private static final ObjectMapper OBJECT_MAPPER = createObjectMapper();

    private StatisticalSignificanceAnalyzer() {
    }

    private static ObjectMapper createObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        return mapper;
    }

    /**
     * Runs paired statistical significance tests comparing {@code algoSamples} against
     * {@code baselineSamples} on the specified {@link MetricKey}.
     *
     * <p>Edge cases are handled cleanly without ever producing {@code NaN} or {@code Infinity}:
     * when {@code n < 2} (insufficient degrees of freedom) or when paired differences have zero
     * variance ({@code s_d < 1e-12}), Cohen's d is {@code 0.0} and the t-statistic is {@code 0.0};
     * for {@code n < 2} the p-value is {@code 1.0} (cannot reject the null from a single sample),
     * while for {@code n >= 2} with zero variance the t-test p-value is {@code 1.0} if
     * {@code |meanDiff| < 1e-12} and {@code 0.0} otherwise.</p>
     *
     * @param algoName        candidate algorithm name
     * @param baselineName    baseline algorithm name
     * @param metric          evaluated metric key
     * @param algoSamples     per-seed metric observations for the candidate algorithm
     * @param baselineSamples per-seed metric observations for the baseline algorithm
     * @return immutable {@link SignificanceComparison}
     */
    public static SignificanceComparison comparePaired(
            String algoName,
            String baselineName,
            MetricKey metric,
            double[] algoSamples,
            double[] baselineSamples) {
        if (algoName == null || algoName.trim().isEmpty()) {
            throw new IllegalArgumentException("algoName must not be null or blank");
        }
        if (baselineName == null || baselineName.trim().isEmpty()) {
            throw new IllegalArgumentException("baselineName must not be null or blank");
        }
        if (metric == null) {
            throw new IllegalArgumentException("MetricKey must not be null");
        }
        if (algoSamples == null || baselineSamples == null) {
            throw new IllegalArgumentException("Sample arrays must not be null");
        }
        if (algoSamples.length != baselineSamples.length) {
            throw new IllegalArgumentException(
                    "Paired sample arrays must have equal length: algo="
                            + algoSamples.length + ", baseline=" + baselineSamples.length
            );
        }

        double[] validAlgo = new double[algoSamples.length];
        double[] validBase = new double[baselineSamples.length];
        int n = 0;
        for (int i = 0; i < algoSamples.length; i++) {
            double a = algoSamples[i];
            double b = baselineSamples[i];
            if (Double.isFinite(a) && Double.isFinite(b)) {
                validAlgo[n] = a;
                validBase[n] = b;
                n++;
            }
        }

        String trimmedAlgo = algoName.trim();
        String trimmedBase = baselineName.trim();

        if (n == 0) {
            return new SignificanceComparison(
                    trimmedAlgo,
                    trimmedBase,
                    metric.getKey(),
                    metric.isHigherIsBetter(),
                    0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    1.0,
                    0.0,
                    1.0,
                    0.0,
                    0.0,
                    0.0,
                    SignificanceComparison.DIRECTION_TIE
            );
        }

        double[] diffs = new double[n];
        for (int i = 0; i < n; i++) {
            diffs[i] = validAlgo[i] - validBase[i];
        }

        double algoMean = computeMean(validAlgo, n);
        double algoStd = computeSampleStdDev(validAlgo, n, algoMean);
        double baseMean = computeMean(validBase, n);
        double baseStd = computeSampleStdDev(validBase, n, baseMean);
        double meanDiff = computeMean(diffs, n);
        double diffStd = computeSampleStdDev(diffs, n, meanDiff);

        String direction = resolveDirection(meanDiff, metric.isHigherIsBetter());

        double pairedT;
        double tPValue;
        double cohensD;
        double ci95Low;
        double ci95High;

        if (n < 2) {
            pairedT = 0.0;
            tPValue = 1.0;
            cohensD = 0.0;
            ci95Low = meanDiff;
            ci95High = meanDiff;
        } else if (diffStd < EPSILON) {
            pairedT = 0.0;
            tPValue = Math.abs(meanDiff) < EPSILON ? 1.0 : 0.0;
            cohensD = 0.0;
            ci95Low = meanDiff;
            ci95High = meanDiff;
        } else {
            double standardError = diffStd / Math.sqrt(n);
            pairedT = meanDiff / standardError;
            int df = n - 1;
            tPValue = studentTTwoSidedPValue(pairedT, df);
            cohensD = meanDiff / diffStd;
            double tCritical = tCriticalTwoSided(df, 0.05);
            double margin = tCritical * standardError;
            ci95Low = meanDiff - margin;
            ci95High = meanDiff + margin;
        }

        WilcoxonResult wilcoxon = computeWilcoxonSignedRank(diffs, n);

        return new SignificanceComparison(
                trimmedAlgo,
                trimmedBase,
                metric.getKey(),
                metric.isHigherIsBetter(),
                n,
                algoMean,
                algoStd,
                baseMean,
                baseStd,
                meanDiff,
                pairedT,
                tPValue,
                wilcoxon.statistic,
                wilcoxon.pValue,
                cohensD,
                ci95Low,
                ci95High,
                direction
        );
    }

    /**
     * Extracts paired per-seed samples from an {@link AggregatedBenchmarkReport} and compares
     * every non-baseline algorithm against {@link #DEFAULT_BASELINE} ({@code "T_Most"}).
     *
     * @param report aggregated multi-seed benchmark report
     * @param metric target metric key
     * @return immutable list of {@link SignificanceComparison} entries
     */
    public static List<SignificanceComparison> analyzeReport(
            AggregatedBenchmarkReport report,
            MetricKey metric) {
        return analyzeReport(report, DEFAULT_BASELINE, metric);
    }

    /**
     * Extracts paired per-seed samples from an {@link AggregatedBenchmarkReport} and compares
     * every non-baseline algorithm against {@code baselineName} (defaults to {@code "T_Most"}
     * when {@code baselineName} is null or blank).
     *
     * <p>Per-seed pairing relies on the deterministic seed-major run ordering produced by
     * {@link MultiSeedBenchmarkRunner}, grouping {@link AggregatedBenchmarkReport#getRawRuns()}
     * by algorithm name while preserving seed alignment.</p>
     *
     * @param report       aggregated multi-seed benchmark report
     * @param baselineName baseline algorithm name (defaults to {@code "T_Most"} if null/blank)
     * @param metric       target metric key
     * @return immutable list of {@link SignificanceComparison} entries
     */
    public static List<SignificanceComparison> analyzeReport(
            AggregatedBenchmarkReport report,
            String baselineName,
            MetricKey metric) {
        if (report == null) {
            throw new IllegalArgumentException("AggregatedBenchmarkReport must not be null");
        }
        if (metric == null) {
            throw new IllegalArgumentException("MetricKey must not be null");
        }

        List<SimulationResult> rawRuns = report.getRawRuns();
        if (rawRuns.isEmpty()) {
            return Collections.emptyList();
        }

        Map<String, List<SimulationResult>> runsByAlgo = new LinkedHashMap<>();
        for (SimulationResult run : rawRuns) {
            if (run == null || run.getAlgorithmName() == null || run.getAlgorithmName().trim().isEmpty()) {
                continue;
            }
            String name = run.getAlgorithmName().trim();
            runsByAlgo.computeIfAbsent(name, k -> new ArrayList<>()).add(run);
        }

        if (runsByAlgo.isEmpty()) {
            return Collections.emptyList();
        }

        String resolvedBaseline = (baselineName == null || baselineName.trim().isEmpty())
                ? DEFAULT_BASELINE
                : baselineName.trim();

        List<SimulationResult> baselineRuns = runsByAlgo.get(resolvedBaseline);
        if (baselineRuns == null || baselineRuns.isEmpty()) {
            throw new IllegalArgumentException(
                    "Baseline algorithm '" + resolvedBaseline + "' not found in AggregatedBenchmarkReport"
            );
        }

        Set<String> orderedAlgos = new LinkedHashSet<>();
        for (AggregatedAlgorithmMetrics agg : report.getAggregatedResults()) {
            if (agg != null && agg.getAlgorithmName() != null && runsByAlgo.containsKey(agg.getAlgorithmName().trim())) {
                orderedAlgos.add(agg.getAlgorithmName().trim());
            }
        }
        orderedAlgos.addAll(runsByAlgo.keySet());

        List<SignificanceComparison> comparisons = new ArrayList<>();
        for (String algo : orderedAlgos) {
            if (resolvedBaseline.equals(algo)) {
                continue;
            }
            List<SimulationResult> algoRuns = runsByAlgo.get(algo);
            int pairedLen = Math.min(algoRuns.size(), baselineRuns.size());
            double[] aBuf = new double[pairedLen];
            double[] bBuf = new double[pairedLen];
            int validCount = 0;
            for (int i = 0; i < pairedLen; i++) {
                Double aVal = metric.extract(algoRuns.get(i));
                Double bVal = metric.extract(baselineRuns.get(i));
                if (aVal != null && bVal != null
                        && Double.isFinite(aVal.doubleValue())
                        && Double.isFinite(bVal.doubleValue())) {
                    aBuf[validCount] = aVal.doubleValue();
                    bBuf[validCount] = bVal.doubleValue();
                    validCount++;
                }
            }
            double[] aSamples = Arrays.copyOf(aBuf, validCount);
            double[] bSamples = Arrays.copyOf(bBuf, validCount);
            comparisons.add(comparePaired(algo, resolvedBaseline, metric, aSamples, bSamples));
        }

        return Collections.unmodifiableList(comparisons);
    }

    /**
     * Renders a list of {@link SignificanceComparison} records as a publication-ready GitHub
     * Flavored Markdown table.
     *
     * @param title optional section heading
     * @param rows  comparison rows
     * @return Markdown table string
     */
    public static String toMarkdownTable(String title, List<SignificanceComparison> rows) {
        StringBuilder sb = new StringBuilder();
        if (title != null && !title.trim().isEmpty()) {
            sb.append("### ").append(escapeMarkdownText(title.trim())).append("\n\n");
        }
        sb.append("| Algorithm | Baseline | Metric | n | Algo (Mean ± SD) | Baseline (Mean ± SD) "
                + "| Mean Diff | 95% CI | t-stat | t p-value | Wilcoxon W | Wilcoxon p | Cohen's d | Sig. | Direction |\n");
        sb.append("| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | :---: | :---: |\n");

        if (rows != null) {
            for (SignificanceComparison r : rows) {
                if (r == null) {
                    continue;
                }
                sb.append("| ").append(escapeMarkdownText(r.getAlgorithmName()))
                        .append(" | ").append(escapeMarkdownText(r.getBaselineName()))
                        .append(" | ").append(escapeMarkdownText(r.getMetric()))
                        .append(" | ").append(r.getSampleCount())
                        .append(" | ").append(String.format(Locale.US, "%.4f ± %.4f", r.getAlgoMean(), r.getAlgoStd()))
                        .append(" | ").append(String.format(Locale.US, "%.4f ± %.4f", r.getBaselineMean(), r.getBaselineStd()))
                        .append(" | ").append(String.format(Locale.US, "%+.4f", r.getMeanDiff()))
                        .append(" | ").append(String.format(Locale.US, "[%.4f, %.4f]", r.getCi95Low(), r.getCi95High()))
                        .append(" | ").append(String.format(Locale.US, "%.3f", r.getPairedTStatistic()))
                        .append(" | ").append(String.format(Locale.US, "%.4f", r.getTTestPValue()))
                        .append(" | ").append(String.format(Locale.US, "%.1f", r.getWilcoxonStatistic()))
                        .append(" | ").append(String.format(Locale.US, "%.4f", r.getWilcoxonPValue()))
                        .append(" | ").append(String.format(Locale.US, "%.3f", r.getCohensD()))
                        .append(" | ").append(significanceStars(r.getTTestPValue()))
                        .append(" | ").append(escapeMarkdownText(r.getDirection()))
                        .append(" |\n");
            }
        }
        sb.append("\n_Significance levels (two-sided paired t-test): `***` p < 0.001, `**` p < 0.01, `*` p < 0.05, `ns` not significant._\n");
        return sb.toString();
    }

    /**
     * Serializes any comparison object, list, or report payload to pretty-printed JSON via Jackson.
     *
     * @param obj object to serialize
     * @return indented JSON string
     */
    public static String toJson(Object obj) {
        if (obj == null) {
            throw new IllegalArgumentException("Object to serialize must not be null");
        }
        try {
            return OBJECT_MAPPER.writeValueAsString(obj);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize object to JSON", e);
        }
    }

    /**
     * Computes the exact two-sided Student's t-distribution p-value
     * {@code P(|T_df| >= |t|) = I_{df / (df + t^2)}(df / 2, 1 / 2)}.
     *
     * @param tStatistic       Student's t-statistic
     * @param degreesOfFreedom positive degrees of freedom ({@code >= 1})
     * @return exact two-sided p-value in {@code [0.0, 1.0]}
     */
    public static double studentTTwoSidedPValue(double tStatistic, int degreesOfFreedom) {
        if (degreesOfFreedom < 1) {
            throw new IllegalArgumentException("degreesOfFreedom must be >= 1, got: " + degreesOfFreedom);
        }
        if (!Double.isFinite(tStatistic)) {
            return 0.0;
        }
        double absT = Math.abs(tStatistic);
        if (absT < 1e-15) {
            return 1.0;
        }
        double df = degreesOfFreedom;
        double x = df / (df + absT * absT);
        double p = regularizedIncompleteBeta(x, 0.5 * df, 0.5);
        return clamp01(p);
    }

    /**
     * Computes the two-sided Student's t critical value {@code t_{1 - alpha/2, df}} satisfying
     * {@code P(|T_df| >= t) = alpha} via monotonic bisection over {@link #studentTTwoSidedPValue}.
     *
     * @param degreesOfFreedom positive degrees of freedom ({@code >= 1})
     * @param alpha            two-sided significance level in {@code (0, 1)} (e.g., {@code 0.05} for 95% CI)
     * @return positive critical value
     */
    public static double tCriticalTwoSided(int degreesOfFreedom, double alpha) {
        if (degreesOfFreedom < 1) {
            throw new IllegalArgumentException("degreesOfFreedom must be >= 1, got: " + degreesOfFreedom);
        }
        if (!Double.isFinite(alpha) || alpha <= 0.0 || alpha >= 1.0) {
            throw new IllegalArgumentException("alpha must be within (0, 1), got: " + alpha);
        }
        double lo = 0.0;
        double hi = 1.0;
        while (studentTTwoSidedPValue(hi, degreesOfFreedom) > alpha && hi < 1e12) {
            hi *= 2.0;
        }
        for (int iter = 0; iter < 80; iter++) {
            double mid = 0.5 * (lo + hi);
            double p = studentTTwoSidedPValue(mid, degreesOfFreedom);
            if (p > alpha) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return 0.5 * (lo + hi);
    }

    /**
     * Evaluates the regularized incomplete beta function {@code I_x(a, b)} using Lanczos log-gamma
     * and modified Lentz continued-fraction evaluation with symmetry transformation.
     */
    static double regularizedIncompleteBeta(double x, double a, double b) {
        if (a <= 0.0 || b <= 0.0 || !Double.isFinite(x)) {
            throw new IllegalArgumentException("Invalid incomplete beta parameters");
        }
        if (x <= 0.0) {
            return 0.0;
        }
        if (x >= 1.0) {
            return 1.0;
        }
        if (x > (a + 1.0) / (a + b + 2.0)) {
            return clamp01(1.0 - regularizedIncompleteBeta(1.0 - x, b, a));
        }
        double logBeta = logGamma(a) + logGamma(b) - logGamma(a + b);
        double logFront = a * Math.log(x) + b * Math.log(1.0 - x) - logBeta;
        double front = Math.exp(logFront) / a;
        return clamp01(front * betaContinuedFraction(x, a, b));
    }

    /**
     * Modified Lentz algorithm for the incomplete beta continued fraction.
     */
    private static double betaContinuedFraction(double x, double a, double b) {
        double qab = a + b;
        double qap = a + 1.0;
        double qam = a - 1.0;
        double c = 1.0;
        double d = 1.0 - qab * x / qap;
        if (Math.abs(d) < FP_MIN) {
            d = FP_MIN;
        }
        d = 1.0 / d;
        double h = d;

        for (int m = 1; m <= BETA_CF_MAX_ITER; m++) {
            int m2 = 2 * m;

            // Even step
            double aa = m * (b - m) * x / ((qam + m2) * (a + m2));
            d = 1.0 + aa * d;
            if (Math.abs(d) < FP_MIN) {
                d = FP_MIN;
            }
            c = 1.0 + aa / c;
            if (Math.abs(c) < FP_MIN) {
                c = FP_MIN;
            }
            d = 1.0 / d;
            h *= d * c;

            // Odd step
            aa = -(a + m) * (qab + m) * x / ((a + m2) * (qap + m2));
            d = 1.0 + aa * d;
            if (Math.abs(d) < FP_MIN) {
                d = FP_MIN;
            }
            c = 1.0 + aa / c;
            if (Math.abs(c) < FP_MIN) {
                c = FP_MIN;
            }
            d = 1.0 / d;
            double delta = d * c;
            h *= delta;
            if (Math.abs(delta - 1.0) < BETA_CF_EPS) {
                break;
            }
        }
        return h;
    }

    /**
     * Lanczos approximation of {@code ln(Gamma(z))} for {@code z > 0}.
     */
    static double logGamma(double z) {
        if (z <= 0.0 || !Double.isFinite(z)) {
            throw new IllegalArgumentException("logGamma requires finite z > 0, got: " + z);
        }
        if (z < 0.5) {
            return Math.log(Math.PI / Math.sin(Math.PI * z)) - logGamma(1.0 - z);
        }
        double zm1 = z - 1.0;
        double x = LANCZOS_P[0];
        for (int i = 1; i < LANCZOS_P.length; i++) {
            x += LANCZOS_P[i] / (zm1 + i);
        }
        double t = zm1 + LANCZOS_G + 0.5;
        return 0.5 * Math.log(2.0 * Math.PI) + (zm1 + 0.5) * Math.log(t) - t + Math.log(x);
    }

    /**
     * Complementary error function {@code erfc(u)} for {@code u >= 0}, evaluated to near machine
     * precision using a positive-term series for {@code u < 2} and Laplace's continued fraction
     * (modified Lentz) for {@code u >= 2}.
     */
    static double erfcNonNegative(double u) {
        if (u <= 0.0) {
            return 1.0;
        }
        if (u > 26.5) {
            return 0.0;
        }
        double u2 = u * u;
        if (u < 2.0) {
            double term = u;
            double sum = term;
            for (int k = 1; k <= 100; k++) {
                term *= (2.0 * u2) / (2 * k + 1);
                sum += term;
                if (term <= sum * 1e-16) {
                    break;
                }
            }
            double erf = (2.0 / SQRT_PI) * Math.exp(-u2) * sum;
            return clamp01(1.0 - erf);
        }

        // Laplace's continued fraction: erfc(u) = (exp(-u^2) / sqrt(pi)) / (u + 0.5/(u + 1.0/(u + 1.5/...)))
        double b = u;
        double c = 1.0 / FP_MIN;
        double d = 1.0 / b;
        double h = d;
        for (int k = 1; k <= 200; k++) {
            double a = 0.5 * k;
            d = b + a * d;
            if (Math.abs(d) < FP_MIN) {
                d = FP_MIN;
            }
            c = b + a / c;
            if (Math.abs(c) < FP_MIN) {
                c = FP_MIN;
            }
            d = 1.0 / d;
            double delta = c * d;
            h *= delta;
            if (Math.abs(delta - 1.0) < 1e-15) {
                break;
            }
        }
        return clamp01((Math.exp(-u2) / SQRT_PI) * h);
    }

    private static WilcoxonResult computeWilcoxonSignedRank(double[] diffs, int n) {
        List<SignedDiff> nonZero = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double d = diffs[i];
            if (Math.abs(d) >= EPSILON) {
                nonZero.add(new SignedDiff(Math.abs(d), d > 0.0));
            }
        }

        int m = nonZero.size();
        if (m == 0) {
            return new WilcoxonResult(0.0, 1.0);
        }

        nonZero.sort(Comparator.comparingDouble(sd -> sd.absValue));

        double[] ranks = new double[m];
        double tieCorrectionSum = 0.0;
        int idx = 0;
        while (idx < m) {
            int end = idx + 1;
            while (end < m && Math.abs(nonZero.get(end).absValue - nonZero.get(idx).absValue) < EPSILON) {
                end++;
            }
            double avgRank = 0.5 * ((idx + 1) + end);
            for (int k = idx; k < end; k++) {
                ranks[k] = avgRank;
            }
            int tieCount = end - idx;
            if (tieCount > 1) {
                tieCorrectionSum += (double) tieCount * ((double) tieCount * tieCount - 1.0);
            }
            idx = end;
        }

        double wPlus = 0.0;
        double wMinus = 0.0;
        for (int i = 0; i < m; i++) {
            if (nonZero.get(i).positive) {
                wPlus += ranks[i];
            } else {
                wMinus += ranks[i];
            }
        }
        double wStat = Math.min(wPlus, wMinus);

        double pValue;
        if (m <= WILCOXON_EXACT_THRESHOLD) {
            double totalRankSum = 0.5 * m * (m + 1.0);
            long extremeCount = countExactWilcoxonExtreme(ranks, 0, 0.0, totalRankSum, wStat + EPSILON);
            pValue = clamp01((double) extremeCount / (double) (1L << m));
        } else {
            double meanW = 0.25 * m * (m + 1.0);
            double varW = (m * (m + 1.0) * (2.0 * m + 1.0) - 0.5 * tieCorrectionSum) / 24.0;
            if (varW <= 1e-15) {
                pValue = 1.0;
            } else {
                double z = Math.max(0.0, Math.abs(wStat - meanW) - 0.5) / Math.sqrt(varW);
                pValue = clamp01(erfcNonNegative(z / SQRT_2));
            }
        }

        return new WilcoxonResult(wStat, pValue);
    }

    private static long countExactWilcoxonExtreme(
            double[] ranks,
            int index,
            double currentPlus,
            double totalRankSum,
            double threshold) {
        if (index == ranks.length) {
            double wMin = Math.min(currentPlus, totalRankSum - currentPlus);
            return wMin <= threshold ? 1L : 0L;
        }
        return countExactWilcoxonExtreme(ranks, index + 1, currentPlus, totalRankSum, threshold)
                + countExactWilcoxonExtreme(ranks, index + 1, currentPlus + ranks[index], totalRankSum, threshold);
    }

    private static double computeMean(double[] values, int n) {
        double sum = 0.0;
        for (int i = 0; i < n; i++) {
            sum += values[i];
        }
        return sum / n;
    }

    private static double computeSampleStdDev(double[] values, int n, double mean) {
        if (n < 2) {
            return 0.0;
        }
        double sqDiffSum = 0.0;
        for (int i = 0; i < n; i++) {
            double diff = values[i] - mean;
            sqDiffSum += diff * diff;
        }
        return Math.sqrt(sqDiffSum / (n - 1));
    }

    private static String resolveDirection(double meanDiff, boolean higherIsBetter) {
        if (Math.abs(meanDiff) < EPSILON) {
            return SignificanceComparison.DIRECTION_TIE;
        }
        if (higherIsBetter) {
            return meanDiff > 0.0 ? SignificanceComparison.DIRECTION_BETTER : SignificanceComparison.DIRECTION_WORSE;
        }
        return meanDiff < 0.0 ? SignificanceComparison.DIRECTION_BETTER : SignificanceComparison.DIRECTION_WORSE;
    }

    private static String significanceStars(double pValue) {
        if (pValue < 0.001) {
            return "***";
        }
        if (pValue < 0.01) {
            return "**";
        }
        if (pValue < 0.05) {
            return "*";
        }
        return "ns";
    }

    private static String escapeMarkdownText(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("|", "\\|").replace("\r", " ").replace("\n", " ");
    }

    private static double clamp01(double value) {
        if (!Double.isFinite(value)) {
            return 1.0;
        }
        if (value <= 0.0) {
            return 0.0;
        }
        if (value >= 1.0) {
            return 1.0;
        }
        return value;
    }

    private static final class SignedDiff {
        final double absValue;
        final boolean positive;

        SignedDiff(double absValue, boolean positive) {
            this.absValue = absValue;
            this.positive = positive;
        }
    }

    private static final class WilcoxonResult {
        final double statistic;
        final double pValue;

        WilcoxonResult(double statistic, double pValue) {
            this.statistic = statistic;
            this.pValue = pValue;
        }
    }
}
