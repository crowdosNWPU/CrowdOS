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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.Objects;

/**
 * Immutable, Jackson-serializable statistical comparison summary between a candidate algorithm
 * and a baseline algorithm on a single evaluation metric across paired multi-seed runs.
 *
 * <p>Reports descriptive statistics, paired two-sided Student's t-test, paired two-sided
 * Wilcoxon signed-rank test, paired Cohen's d effect size, 95% confidence interval for the
 * paired mean difference, significance indicators at &alpha; = 0.05 and &alpha; = 0.01, and
 * optimization-aware performance direction ({@code BETTER}, {@code WORSE}, or {@code TIE}).</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonPropertyOrder({
        "algorithmName",
        "baselineName",
        "metric",
        "higherIsBetter",
        "sampleCount",
        "algoMean",
        "algoStd",
        "baselineMean",
        "baselineStd",
        "meanDiff",
        "pairedTStatistic",
        "tTestPValue",
        "wilcoxonStatistic",
        "wilcoxonPValue",
        "cohensD",
        "ci95Low",
        "ci95High",
        "significantAt005",
        "significantAt001",
        "direction"
})
public final class SignificanceComparison {

    public static final String DIRECTION_BETTER = "BETTER";
    public static final String DIRECTION_WORSE = "WORSE";
    public static final String DIRECTION_TIE = "TIE";

    private final String algorithmName;
    private final String baselineName;
    private final String metric;
    private final boolean higherIsBetter;
    private final int sampleCount;
    private final double algoMean;
    private final double algoStd;
    private final double baselineMean;
    private final double baselineStd;
    private final double meanDiff;
    private final double pairedTStatistic;
    private final double tTestPValue;
    private final double wilcoxonStatistic;
    private final double wilcoxonPValue;
    private final double cohensD;
    private final double ci95Low;
    private final double ci95High;
    private final boolean significantAt005;
    private final boolean significantAt001;
    private final String direction;

    /**
     * Convenience constructor deriving {@code significantAt005} and {@code significantAt001}
     * directly from {@code tTestPValue}.
     */
    public SignificanceComparison(
            String algorithmName,
            String baselineName,
            String metric,
            boolean higherIsBetter,
            int sampleCount,
            double algoMean,
            double algoStd,
            double baselineMean,
            double baselineStd,
            double meanDiff,
            double pairedTStatistic,
            double tTestPValue,
            double wilcoxonStatistic,
            double wilcoxonPValue,
            double cohensD,
            double ci95Low,
            double ci95High,
            String direction) {
        this(
                algorithmName,
                baselineName,
                metric,
                higherIsBetter,
                sampleCount,
                algoMean,
                algoStd,
                baselineMean,
                baselineStd,
                meanDiff,
                pairedTStatistic,
                tTestPValue,
                wilcoxonStatistic,
                wilcoxonPValue,
                cohensD,
                ci95Low,
                ci95High,
                sanitizeProbability(tTestPValue) < 0.05,
                sanitizeProbability(tTestPValue) < 0.01,
                direction
        );
    }

    /**
     * Full constructor used by Jackson deserialization and direct immutable construction.
     */
    @JsonCreator
    public SignificanceComparison(
            @JsonProperty("algorithmName") String algorithmName,
            @JsonProperty("baselineName") String baselineName,
            @JsonProperty("metric") String metric,
            @JsonProperty("higherIsBetter") boolean higherIsBetter,
            @JsonProperty("sampleCount") int sampleCount,
            @JsonProperty("algoMean") double algoMean,
            @JsonProperty("algoStd") double algoStd,
            @JsonProperty("baselineMean") double baselineMean,
            @JsonProperty("baselineStd") double baselineStd,
            @JsonProperty("meanDiff") double meanDiff,
            @JsonProperty("pairedTStatistic") double pairedTStatistic,
            @JsonProperty("tTestPValue") double tTestPValue,
            @JsonProperty("wilcoxonStatistic") double wilcoxonStatistic,
            @JsonProperty("wilcoxonPValue") double wilcoxonPValue,
            @JsonProperty("cohensD") double cohensD,
            @JsonProperty("ci95Low") double ci95Low,
            @JsonProperty("ci95High") double ci95High,
            @JsonProperty("significantAt005") boolean significantAt005,
            @JsonProperty("significantAt001") boolean significantAt001,
            @JsonProperty("direction") String direction) {
        this.algorithmName = algorithmName == null ? "" : algorithmName;
        this.baselineName = baselineName == null ? "" : baselineName;
        this.metric = metric == null ? "" : metric;
        this.higherIsBetter = higherIsBetter;
        this.sampleCount = Math.max(0, sampleCount);
        this.algoMean = sanitizeFinite(algoMean);
        this.algoStd = sanitizeNonNegativeFinite(algoStd);
        this.baselineMean = sanitizeFinite(baselineMean);
        this.baselineStd = sanitizeNonNegativeFinite(baselineStd);
        this.meanDiff = sanitizeFinite(meanDiff);
        this.pairedTStatistic = sanitizeFinite(pairedTStatistic);
        this.tTestPValue = sanitizeProbability(tTestPValue);
        this.wilcoxonStatistic = sanitizeNonNegativeFinite(wilcoxonStatistic);
        this.wilcoxonPValue = sanitizeProbability(wilcoxonPValue);
        this.cohensD = sanitizeFinite(cohensD);
        this.ci95Low = sanitizeFinite(ci95Low);
        this.ci95High = sanitizeFinite(ci95High);
        this.significantAt005 = significantAt005;
        this.significantAt001 = significantAt001;
        this.direction = normalizeDirection(direction);
    }

    @JsonProperty("algorithmName")
    public String getAlgorithmName() {
        return algorithmName;
    }

    @JsonProperty("baselineName")
    public String getBaselineName() {
        return baselineName;
    }

    @JsonProperty("metric")
    public String getMetric() {
        return metric;
    }

    @JsonProperty("higherIsBetter")
    public boolean isHigherIsBetter() {
        return higherIsBetter;
    }

    @JsonProperty("sampleCount")
    public int getSampleCount() {
        return sampleCount;
    }

    @JsonProperty("algoMean")
    public double getAlgoMean() {
        return algoMean;
    }

    @JsonProperty("algoStd")
    public double getAlgoStd() {
        return algoStd;
    }

    @JsonProperty("baselineMean")
    public double getBaselineMean() {
        return baselineMean;
    }

    @JsonProperty("baselineStd")
    public double getBaselineStd() {
        return baselineStd;
    }

    @JsonProperty("meanDiff")
    public double getMeanDiff() {
        return meanDiff;
    }

    @JsonProperty("pairedTStatistic")
    public double getPairedTStatistic() {
        return pairedTStatistic;
    }

    @JsonProperty("tTestPValue")
    public double getTTestPValue() {
        return tTestPValue;
    }

    @JsonProperty("wilcoxonStatistic")
    public double getWilcoxonStatistic() {
        return wilcoxonStatistic;
    }

    @JsonProperty("wilcoxonPValue")
    public double getWilcoxonPValue() {
        return wilcoxonPValue;
    }

    @JsonProperty("cohensD")
    public double getCohensD() {
        return cohensD;
    }

    @JsonProperty("ci95Low")
    public double getCi95Low() {
        return ci95Low;
    }

    @JsonProperty("ci95High")
    public double getCi95High() {
        return ci95High;
    }

    @JsonProperty("significantAt005")
    public boolean isSignificantAt005() {
        return significantAt005;
    }

    @JsonProperty("significantAt001")
    public boolean isSignificantAt001() {
        return significantAt001;
    }

    @JsonProperty("direction")
    public String getDirection() {
        return direction;
    }

    private static double sanitizeFinite(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return value == -0.0 ? 0.0 : value;
    }

    private static double sanitizeNonNegativeFinite(double value) {
        double finite = sanitizeFinite(value);
        return finite < 0.0 ? 0.0 : finite;
    }

    private static double sanitizeProbability(double value) {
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

    private static String normalizeDirection(String direction) {
        if (DIRECTION_BETTER.equals(direction) || DIRECTION_WORSE.equals(direction) || DIRECTION_TIE.equals(direction)) {
            return direction;
        }
        return DIRECTION_TIE;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof SignificanceComparison)) {
            return false;
        }
        SignificanceComparison that = (SignificanceComparison) o;
        return higherIsBetter == that.higherIsBetter
                && sampleCount == that.sampleCount
                && Double.compare(that.algoMean, algoMean) == 0
                && Double.compare(that.algoStd, algoStd) == 0
                && Double.compare(that.baselineMean, baselineMean) == 0
                && Double.compare(that.baselineStd, baselineStd) == 0
                && Double.compare(that.meanDiff, meanDiff) == 0
                && Double.compare(that.pairedTStatistic, pairedTStatistic) == 0
                && Double.compare(that.tTestPValue, tTestPValue) == 0
                && Double.compare(that.wilcoxonStatistic, wilcoxonStatistic) == 0
                && Double.compare(that.wilcoxonPValue, wilcoxonPValue) == 0
                && Double.compare(that.cohensD, cohensD) == 0
                && Double.compare(that.ci95Low, ci95Low) == 0
                && Double.compare(that.ci95High, ci95High) == 0
                && significantAt005 == that.significantAt005
                && significantAt001 == that.significantAt001
                && Objects.equals(algorithmName, that.algorithmName)
                && Objects.equals(baselineName, that.baselineName)
                && Objects.equals(metric, that.metric)
                && Objects.equals(direction, that.direction);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                algorithmName, baselineName, metric, higherIsBetter, sampleCount,
                algoMean, algoStd, baselineMean, baselineStd, meanDiff,
                pairedTStatistic, tTestPValue, wilcoxonStatistic, wilcoxonPValue,
                cohensD, ci95Low, ci95High, significantAt005, significantAt001, direction
        );
    }

    @Override
    public String toString() {
        return "SignificanceComparison{"
                + "algorithmName='" + algorithmName + '\''
                + ", baselineName='" + baselineName + '\''
                + ", metric='" + metric + '\''
                + ", sampleCount=" + sampleCount
                + ", meanDiff=" + meanDiff
                + ", pairedTStatistic=" + pairedTStatistic
                + ", tTestPValue=" + tTestPValue
                + ", wilcoxonStatistic=" + wilcoxonStatistic
                + ", wilcoxonPValue=" + wilcoxonPValue
                + ", cohensD=" + cohensD
                + ", direction='" + direction + '\''
                + '}';
    }
}
