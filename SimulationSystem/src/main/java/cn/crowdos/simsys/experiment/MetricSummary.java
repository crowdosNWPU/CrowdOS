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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Aggregated descriptive statistics (mean, unbiased sample standard deviation, min, max, sample count)
 * for a metric collected across multiple random seeds.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class MetricSummary {

    private double mean;
    private double stdDev;
    private double min;
    private double max;
    private int sampleCount;

    /**
     * Default no-arg constructor for Jackson deserialization.
     */
    public MetricSummary() {
    }

    public MetricSummary(double mean, double stdDev, double min, double max, int sampleCount) {
        this.mean = mean;
        this.stdDev = stdDev;
        this.min = min;
        this.max = max;
        this.sampleCount = sampleCount;
    }

    /**
     * Computes a {@link MetricSummary} from a list of numeric observations.
     *
     * <p>Uses the unbiased sample standard deviation denominator ({@code n - 1}) when
     * {@code n > 1}, and {@code 0.0} when {@code n <= 1}. Null and non-finite entries are ignored.</p>
     *
     * @param values numeric observations
     * @return computed {@link MetricSummary} (zero summary with {@code sampleCount = 0} if no finite values exist)
     */
    public static MetricSummary fromValues(List<Double> values) {
        if (values == null || values.isEmpty()) {
            return new MetricSummary(0.0, 0.0, 0.0, 0.0, 0);
        }
        List<Double> finite = new ArrayList<>(values.size());
        for (Double v : values) {
            if (v != null && Double.isFinite(v.doubleValue())) {
                finite.add(v);
            }
        }
        int n = finite.size();
        if (n == 0) {
            return new MetricSummary(0.0, 0.0, 0.0, 0.0, 0);
        }
        double sum = 0.0;
        double minVal = Double.POSITIVE_INFINITY;
        double maxVal = Double.NEGATIVE_INFINITY;
        for (Double v : finite) {
            double d = v.doubleValue();
            sum += d;
            if (d < minVal) minVal = d;
            if (d > maxVal) maxVal = d;
        }
        double meanVal = sum / n;
        double stdVal = 0.0;
        if (n > 1) {
            double sqDiffSum = 0.0;
            for (Double v : finite) {
                double diff = v.doubleValue() - meanVal;
                sqDiffSum += diff * diff;
            }
            stdVal = Math.sqrt(sqDiffSum / (n - 1));
        }
        return new MetricSummary(meanVal, stdVal, minVal, maxVal, n);
    }

    public double getMean() {
        return mean;
    }

    public void setMean(double mean) {
        this.mean = mean;
    }

    public double getStdDev() {
        return stdDev;
    }

    public void setStdDev(double stdDev) {
        this.stdDev = stdDev;
    }

    public double getMin() {
        return min;
    }

    public void setMin(double min) {
        this.min = min;
    }

    public double getMax() {
        return max;
    }

    public void setMax(double max) {
        this.max = max;
    }

    public int getSampleCount() {
        return sampleCount;
    }

    public void setSampleCount(int sampleCount) {
        this.sampleCount = sampleCount;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MetricSummary)) return false;
        MetricSummary that = (MetricSummary) o;
        return Double.compare(that.mean, mean) == 0
                && Double.compare(that.stdDev, stdDev) == 0
                && Double.compare(that.min, min) == 0
                && Double.compare(that.max, max) == 0
                && sampleCount == that.sampleCount;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mean, stdDev, min, max, sampleCount);
    }

    @Override
    public String toString() {
        return "MetricSummary{"
                + "mean=" + mean
                + ", stdDev=" + stdDev
                + ", min=" + min
                + ", max=" + max
                + ", sampleCount=" + sampleCount
                + '}';
    }
}
