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
package cn.crowdos.dataservice.sensor;

import cn.crowdos.dataservice.repository.SubmissionRepository;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.kernel.sensor.SensorData;
import cn.crowdos.kernel.sensor.SensorManager;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe sensor data ingestion, validation, per-series outlier filtering, bounded history
 * storage, and time-window aggregation pipeline.
 *
 * <p>Optionally bridges accepted readings to kernel {@link SensorManager} and/or
 * {@link SubmissionRepository}.</p>
 */
public class SensorPipelineService {

    public static final int DEFAULT_MAX_HISTORY_PER_SERIES = 1000;
    public static final double DEFAULT_OUTLIER_MAD_THRESHOLD = 3.5;
    public static final int DEFAULT_MIN_SAMPLES_FOR_OUTLIER_FILTER = 4;

    private static final double MAD_CONSISTENCY_CONSTANT = 1.4826;
    private static final double EPSILON = 1e-6;

    private final int maxHistoryPerSeries;
    private final double outlierMadThreshold;
    private final int minSamplesForOutlierFilter;
    private final ConcurrentHashMap<SeriesKey, Deque<SensorData>> historyBySeries = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ValueRange> valueRangesBySensorType = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<SeriesKey, String> taskBindings = new ConcurrentHashMap<>();

    private volatile SensorManager sensorManager;
    private volatile SubmissionRepository submissionRepository;

    public SensorPipelineService() {
        this(
                DEFAULT_MAX_HISTORY_PER_SERIES,
                DEFAULT_OUTLIER_MAD_THRESHOLD,
                DEFAULT_MIN_SAMPLES_FOR_OUTLIER_FILTER,
                null,
                null
        );
    }

    public SensorPipelineService(
            int maxHistoryPerSeries,
            double outlierMadThreshold,
            int minSamplesForOutlierFilter) {
        this(maxHistoryPerSeries, outlierMadThreshold, minSamplesForOutlierFilter, null, null);
    }

    public SensorPipelineService(
            int maxHistoryPerSeries,
            double outlierMadThreshold,
            int minSamplesForOutlierFilter,
            SensorManager sensorManager,
            SubmissionRepository submissionRepository) {
        if (maxHistoryPerSeries < 1) {
            throw new IllegalArgumentException(
                    "maxHistoryPerSeries must be >= 1, got: " + maxHistoryPerSeries
            );
        }
        if (Double.isNaN(outlierMadThreshold) || outlierMadThreshold <= 0.0) {
            throw new IllegalArgumentException(
                    "outlierMadThreshold must be > 0, got: " + outlierMadThreshold
            );
        }
        if (minSamplesForOutlierFilter < 2) {
            throw new IllegalArgumentException(
                    "minSamplesForOutlierFilter must be >= 2, got: " + minSamplesForOutlierFilter
            );
        }
        this.maxHistoryPerSeries = maxHistoryPerSeries;
        this.outlierMadThreshold = outlierMadThreshold;
        this.minSamplesForOutlierFilter = minSamplesForOutlierFilter;
        this.sensorManager = sensorManager;
        this.submissionRepository = submissionRepository;
    }

    /**
     * Configures an optional physical value range bound for a sensor type (inclusive).
     *
     * @param sensorType sensor type identifier
     * @param minValue   minimum allowed finite value
     * @param maxValue   maximum allowed finite value
     */
    public void registerValueRange(String sensorType, double minValue, double maxValue) {
        if (sensorType == null || sensorType.trim().isEmpty()) {
            throw new IllegalArgumentException("sensorType must not be null or blank");
        }
        if (Double.isNaN(minValue) || Double.isNaN(maxValue)
                || Double.isInfinite(minValue) || Double.isInfinite(maxValue)
                || minValue > maxValue) {
            throw new IllegalArgumentException(
                    "Invalid value range [" + minValue + ", " + maxValue + "]"
            );
        }
        valueRangesBySensorType.put(sensorType.trim(), new ValueRange(minValue, maxValue));
    }

    /**
     * Removes a configured physical value range bound for a sensor type.
     *
     * @param sensorType sensor type identifier
     */
    public void clearValueRange(String sensorType) {
        if (sensorType != null && !sensorType.trim().isEmpty()) {
            valueRangesBySensorType.remove(sensorType.trim());
        }
    }

    /**
     * Binds a {@code (deviceId, sensorType)} stream to a task ID so accepted readings are automatically
     * bridged to {@link SubmissionRepository} (when configured).
     *
     * @param deviceId   device identifier
     * @param sensorType sensor type identifier
     * @param taskId     target task identifier
     */
    public void bindTask(String deviceId, String sensorType, String taskId) {
        if (deviceId == null || deviceId.trim().isEmpty()) {
            throw new IllegalArgumentException("deviceId must not be null or blank");
        }
        if (sensorType == null || sensorType.trim().isEmpty()) {
            throw new IllegalArgumentException("sensorType must not be null or blank");
        }
        if (taskId == null || taskId.trim().isEmpty()) {
            throw new IllegalArgumentException("taskId must not be null or blank");
        }
        taskBindings.put(new SeriesKey(deviceId.trim(), sensorType.trim()), taskId.trim());
    }

    /**
     * Removes an automatic task binding for a {@code (deviceId, sensorType)} stream.
     *
     * @param deviceId   device identifier
     * @param sensorType sensor type identifier
     */
    public void unbindTask(String deviceId, String sensorType) {
        if (deviceId == null || deviceId.trim().isEmpty()
                || sensorType == null || sensorType.trim().isEmpty()) {
            return;
        }
        taskBindings.remove(new SeriesKey(deviceId.trim(), sensorType.trim()));
    }

    /**
     * Ingests a single {@link SensorData} reading.
     *
     * @param data incoming sensor data
     * @return {@link SensorIngestResult} indicating acceptance or rejection reason
     */
    public SensorIngestResult ingest(SensorData data) {
        return ingest(data, null);
    }

    /**
     * Ingests a single {@link SensorData} reading, optionally bridging accepted samples to
     * {@link SubmissionRepository} under {@code taskId}.
     *
     * @param data   incoming sensor data
     * @param taskId optional task identifier override for bridging to {@link SubmissionRepository}
     * @return {@link SensorIngestResult} indicating acceptance or rejection reason
     */
    public SensorIngestResult ingest(SensorData data, String taskId) {
        if (data == null) {
            return SensorIngestResult.rejectedInvalid(null, "SensorData must not be null");
        }
        if (data.getDeviceId() == null || data.getDeviceId().trim().isEmpty()) {
            return SensorIngestResult.rejectedInvalid(data, "deviceId must not be null or blank");
        }
        if (data.getSensorType() == null || data.getSensorType().trim().isEmpty()) {
            return SensorIngestResult.rejectedInvalid(data, "sensorType must not be null or blank");
        }
        float value = data.getValue();
        if (Float.isNaN(value) || Float.isInfinite(value)) {
            return SensorIngestResult.rejectedInvalid(data, "Sensor value must be finite: " + value);
        }
        long timestamp = data.getTimestamp();
        if (timestamp <= 0L) {
            return SensorIngestResult.rejectedInvalid(data, "Timestamp must be positive: " + timestamp);
        }

        String deviceId = data.getDeviceId().trim();
        String sensorType = data.getSensorType().trim();
        ValueRange configuredRange = valueRangesBySensorType.get(sensorType);
        if (configuredRange != null && !configuredRange.contains(value)) {
            return SensorIngestResult.rejectedOutlier(
                    data,
                    "Value " + value + " outside configured range ["
                            + configuredRange.min + ", " + configuredRange.max + "]"
            );
        }

        SeriesKey key = new SeriesKey(deviceId, sensorType);
        Deque<SensorData> series = historyBySeries.computeIfAbsent(key, k -> new ArrayDeque<SensorData>());
        SensorData storedCopy = new SensorData(deviceId, sensorType, value, timestamp);

        synchronized (series) {
            if (series.size() >= minSamplesForOutlierFilter && isStatisticalOutlier(series, value)) {
                return SensorIngestResult.rejectedOutlier(
                        data,
                        "Value " + value + " rejected by MAD outlier filter for "
                                + deviceId + "/" + sensorType
                );
            }
            series.addLast(storedCopy);
            while (series.size() > maxHistoryPerSeries) {
                series.pollFirst();
            }
        }

        SensorManager manager = this.sensorManager;
        if (manager != null) {
            synchronized (manager) {
                manager.storeSensorData(deviceId, copySensorData(storedCopy));
            }
        }

        SubmissionRepository repo = this.submissionRepository;
        String effectiveTaskId = (taskId != null && !taskId.trim().isEmpty())
                ? taskId.trim() : taskBindings.get(key);
        if (repo != null && effectiveTaskId != null) {
            repo.save(TaskSubmission.numeric(effectiveTaskId, deviceId, storedCopy.getValue(), storedCopy.getTimestamp()));
        }

        return SensorIngestResult.accepted(copySensorData(storedCopy));
    }

    /**
     * Ingests a batch of {@link SensorData} readings in order.
     *
     * @param batch list of sensor readings
     * @return list of per-sample {@link SensorIngestResult}
     */
    public List<SensorIngestResult> ingestBatch(List<SensorData> batch) {
        return ingestBatch(batch, null);
    }

    /**
     * Ingests a batch of {@link SensorData} readings in order with an optional task ID for repository bridging.
     *
     * @param batch  list of sensor readings
     * @param taskId optional task identifier
     * @return list of per-sample {@link SensorIngestResult}
     */
    public List<SensorIngestResult> ingestBatch(List<SensorData> batch, String taskId) {
        if (batch == null || batch.isEmpty()) {
            return Collections.emptyList();
        }
        List<SensorIngestResult> results = new ArrayList<>(batch.size());
        for (SensorData data : batch) {
            results.add(ingest(data, taskId));
        }
        return Collections.unmodifiableList(results);
    }

    /**
     * Returns a snapshot of all retained history for the given {@code (deviceId, sensorType)}.
     *
     * @param deviceId   device identifier
     * @param sensorType sensor type identifier
     * @return unmodifiable list of retained {@link SensorData} samples
     */
    public List<SensorData> getHistory(String deviceId, String sensorType) {
        return getHistory(deviceId, sensorType, Long.MIN_VALUE, Long.MAX_VALUE);
    }

    /**
     * Returns a snapshot of retained history for {@code (deviceId, sensorType)} within
     * {@code [windowStart, windowEnd]} (inclusive).
     *
     * @param deviceId    device identifier
     * @param sensorType  sensor type identifier
     * @param windowStart inclusive start timestamp
     * @param windowEnd   inclusive end timestamp
     * @return unmodifiable list of matching {@link SensorData} samples
     */
    public List<SensorData> getHistory(String deviceId, String sensorType, long windowStart, long windowEnd) {
        if (deviceId == null || deviceId.trim().isEmpty()
                || sensorType == null || sensorType.trim().isEmpty()
                || windowStart > windowEnd) {
            return Collections.emptyList();
        }
        Deque<SensorData> series = historyBySeries.get(new SeriesKey(deviceId.trim(), sensorType.trim()));
        if (series == null) {
            return Collections.emptyList();
        }
        List<SensorData> result = new ArrayList<>();
        synchronized (series) {
            for (SensorData sample : series) {
                long ts = sample.getTimestamp();
                if (ts >= windowStart && ts <= windowEnd) {
                    result.add(copySensorData(sample));
                }
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Computes aggregate statistics over the inclusive time window {@code [windowStart, windowEnd]}.
     *
     * @param deviceId    device identifier
     * @param sensorType  sensor type identifier
     * @param windowStart inclusive start timestamp
     * @param windowEnd   inclusive end timestamp
     * @return {@link SensorSummary} for the time window
     */
    public SensorSummary summarize(String deviceId, String sensorType, long windowStart, long windowEnd) {
        if (windowStart > windowEnd) {
            throw new IllegalArgumentException(
                    "windowStart (" + windowStart + ") must be <= windowEnd (" + windowEnd + ")"
            );
        }
        String normalizedDevice = deviceId == null ? null : deviceId.trim();
        String normalizedSensor = sensorType == null ? null : sensorType.trim();
        List<SensorData> samples = getHistory(normalizedDevice, normalizedSensor, windowStart, windowEnd);
        if (samples.isEmpty()) {
            return SensorSummary.empty(normalizedDevice, normalizedSensor, windowStart, windowEnd);
        }

        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        double sum = 0.0;
        double latestValue = 0.0;
        long latestTs = Long.MIN_VALUE;

        for (SensorData sample : samples) {
            double v = sample.getValue();
            if (v < min) {
                min = v;
            }
            if (v > max) {
                max = v;
            }
            sum += v;
            if (sample.getTimestamp() >= latestTs) {
                latestTs = sample.getTimestamp();
                latestValue = v;
            }
        }

        return new SensorSummary(
                normalizedDevice,
                normalizedSensor,
                windowStart,
                windowEnd,
                samples.size(),
                min,
                max,
                sum / samples.size(),
                latestValue,
                latestTs
        );
    }

    /**
     * Computes aggregate statistics over the entire retained history of {@code (deviceId, sensorType)}.
     *
     * @param deviceId   device identifier
     * @param sensorType sensor type identifier
     * @return {@link SensorSummary} across all retained readings
     */
    public SensorSummary summarizeAll(String deviceId, String sensorType) {
        return summarize(deviceId, sensorType, Long.MIN_VALUE, Long.MAX_VALUE);
    }

    /**
     * Returns the current number of retained samples for {@code (deviceId, sensorType)}.
     *
     * @param deviceId   device identifier
     * @param sensorType sensor type identifier
     * @return retained sample count
     */
    public int getHistorySize(String deviceId, String sensorType) {
        if (deviceId == null || deviceId.trim().isEmpty()
                || sensorType == null || sensorType.trim().isEmpty()) {
            return 0;
        }
        Deque<SensorData> series = historyBySeries.get(new SeriesKey(deviceId.trim(), sensorType.trim()));
        if (series == null) {
            return 0;
        }
        synchronized (series) {
            return series.size();
        }
    }

    /**
     * Clears retained history for a single {@code (deviceId, sensorType)} stream.
     *
     * @param deviceId   device identifier
     * @param sensorType sensor type identifier
     */
    public void clearHistory(String deviceId, String sensorType) {
        if (deviceId == null || deviceId.trim().isEmpty()
                || sensorType == null || sensorType.trim().isEmpty()) {
            return;
        }
        historyBySeries.remove(new SeriesKey(deviceId.trim(), sensorType.trim()));
    }

    /**
     * Clears all retained sensor series histories.
     */
    public void clearAll() {
        historyBySeries.clear();
    }

    public int getMaxHistoryPerSeries() {
        return maxHistoryPerSeries;
    }

    public double getOutlierMadThreshold() {
        return outlierMadThreshold;
    }

    public int getMinSamplesForOutlierFilter() {
        return minSamplesForOutlierFilter;
    }

    public SensorManager getSensorManager() {
        return sensorManager;
    }

    public void setSensorManager(SensorManager sensorManager) {
        this.sensorManager = sensorManager;
    }

    public SubmissionRepository getSubmissionRepository() {
        return submissionRepository;
    }

    public void setSubmissionRepository(SubmissionRepository submissionRepository) {
        this.submissionRepository = submissionRepository;
    }

    private boolean isStatisticalOutlier(Deque<SensorData> series, float candidateValue) {
        int n = series.size();
        double[] values = new double[n];
        int i = 0;
        for (SensorData sample : series) {
            values[i++] = sample.getValue();
        }
        double median = computeMedian(values);
        double[] absDevs = new double[n];
        for (int j = 0; j < n; j++) {
            absDevs[j] = Math.abs(values[j] - median);
        }
        double mad = computeMedian(absDevs);
        double sigma = MAD_CONSISTENCY_CONSTANT * mad;
        double dev = Math.abs(candidateValue - median);

        if (sigma > EPSILON) {
            return (dev / sigma) > outlierMadThreshold;
        }
        // Fallback tolerance for constant/near-constant historical streams (MAD == 0)
        double baselineTolerance = Math.max(1e-3, Math.abs(median) * 0.05);
        return dev > baselineTolerance * outlierMadThreshold;
    }

    private static double computeMedian(double[] values) {
        double[] sorted = Arrays.copyOf(values, values.length);
        Arrays.sort(sorted);
        int n = sorted.length;
        if ((n & 1) == 1) {
            return sorted[n / 2];
        }
        return (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0;
    }

    private static SensorData copySensorData(SensorData data) {
        return new SensorData(data.getDeviceId(), data.getSensorType(), data.getValue(), data.getTimestamp());
    }

    private static final class SeriesKey {
        final String deviceId;
        final String sensorType;

        SeriesKey(String deviceId, String sensorType) {
            this.deviceId = deviceId;
            this.sensorType = sensorType;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof SeriesKey)) return false;
            SeriesKey that = (SeriesKey) o;
            return Objects.equals(deviceId, that.deviceId)
                    && Objects.equals(sensorType, that.sensorType);
        }

        @Override
        public int hashCode() {
            return Objects.hash(deviceId, sensorType);
        }
    }

    private static final class ValueRange {
        final double min;
        final double max;

        ValueRange(double min, double max) {
            this.min = min;
            this.max = max;
        }

        boolean contains(double value) {
            return value >= min && value <= max;
        }
    }
}
