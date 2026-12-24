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

import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.model.CampaignDetail;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.SubmissionReviewStatus;
import cn.crowdos.server.model.V15Models;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * TRO (Task Result quality Optimization) spatial analytics service for CrowdOS v1.5.0:
 * interpolates a continuous geographic heatmap surface over verified WGS84 numeric submissions
 * using Inverse Distance Weighting (IDW) with an exact zero-distance sample guard.
 */
@Service
public class SpatialInterpolationService {

    public static final int DEFAULT_GRID_SIZE = 12;
    public static final int MIN_GRID_SIZE = 4;
    public static final int MAX_GRID_SIZE = 24;
    public static final double DEFAULT_IDW_POWER = 2.0;
    private static final double EXACT_HIT_EPSILON_METERS = 1e-3;
    private static final double MIN_BBOX_PAD_DEGREES = 0.001;
    private static final String[][] METRIC_ALIAS_GROUPS = new String[][]{
            {"noise_db", "ambientNoiseDb", "ambientDb", "noiseDb", "noise"},
            {"pm25", "pm2_5", "pm25UgM3", "aqi"},
            {"temperature", "temp", "temp_c", "temperatureC"},
            {"lux", "light", "illuminance", "lightLux"},
            {"compassHeadingDeg", "compass", "heading", "headingDeg"}
    };

    private final LiveCrowdServiceImpl liveCrowdService;
    private final RuntimeStateStore stateStore;

    @Autowired
    public SpatialInterpolationService(
            LiveCrowdServiceImpl liveCrowdService,
            RuntimeStateStore stateStore) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
        this.stateStore = Objects.requireNonNull(stateStore, "stateStore must not be null");
    }

    /**
     * Computes an IDW spatial heatmap grid over valid WGS84 numeric samples.
     *
     * @param metric     metric selector ({@code numeric}, {@code ambientDb}, or any numeric key in
     *                   {@code sensorReadings}/{@code formAnswers})
     * @param gridSize   grid cells per axis (clamped to {@code 4..24}, default {@code 12})
     * @param power      IDW decay exponent (clamped to {@code 0.5..6.0}, default {@code 2.0})
     * @param campaignId optional campaign filter (defaults to live active campaign)
     * @return interpolated heatmap cells and underlying point samples
     */
    public V15Models.SpatialHeatmapResponse computeIdwHeatmap(
            String metric,
            Integer gridSize,
            Double power,
            String campaignId) {
        String resolvedMetric = (metric == null || metric.trim().isEmpty()) ? "numeric" : metric.trim();
        int resolvedGrid = gridSize != null
                ? Math.max(MIN_GRID_SIZE, Math.min(MAX_GRID_SIZE, gridSize.intValue()))
                : DEFAULT_GRID_SIZE;
        double resolvedPower = (power != null && Double.isFinite(power.doubleValue()) && power.doubleValue() > 0.0)
                ? Math.max(0.5, Math.min(6.0, power.doubleValue()))
                : DEFAULT_IDW_POWER;

        List<GeoSample> samples = collectSamples(resolvedMetric, campaignId);

        V15Models.SpatialHeatmapResponse resp = new V15Models.SpatialHeatmapResponse();
        resp.setMetric(resolvedMetric);
        resp.setGridSize(resolvedGrid);
        resp.setPower(LiveCrowdServiceImpl.round4(resolvedPower));
        resp.setSampleCount(samples.size());

        if (samples.isEmpty()) {
            resp.setMinLat(0.0);
            resp.setMaxLat(0.0);
            resp.setMinLng(0.0);
            resp.setMaxLng(0.0);
            resp.setMinValue(0.0);
            resp.setMaxValue(0.0);
            resp.setMeanValue(0.0);
            resp.setCells(new ArrayList<V15Models.SpatialHeatmapCell>());
            resp.setSamples(new ArrayList<Map<String, Object>>());
            return resp;
        }

        double minLat = Double.MAX_VALUE;
        double maxLat = -Double.MAX_VALUE;
        double minLng = Double.MAX_VALUE;
        double maxLng = -Double.MAX_VALUE;
        double minVal = Double.MAX_VALUE;
        double maxVal = -Double.MAX_VALUE;
        double sumVal = 0.0;

        List<Map<String, Object>> rawSampleViews = new ArrayList<>(samples.size());
        for (GeoSample s : samples) {
            if (s.lat < minLat) minLat = s.lat;
            if (s.lat > maxLat) maxLat = s.lat;
            if (s.lng < minLng) minLng = s.lng;
            if (s.lng > maxLng) maxLng = s.lng;
            if (s.value < minVal) minVal = s.value;
            if (s.value > maxVal) maxVal = s.value;
            sumVal += s.value;

            Map<String, Object> sampleMap = new LinkedHashMap<>();
            sampleMap.put("lat", Double.valueOf(GeoUtils.round6(s.lat)));
            sampleMap.put("lng", Double.valueOf(GeoUtils.round6(s.lng)));
            sampleMap.put("value", Double.valueOf(LiveCrowdServiceImpl.round4(s.value)));
            sampleMap.put("taskId", s.taskId);
            sampleMap.put("submissionId", s.submissionId);
            sampleMap.put("participantId", s.participantId);
            sampleMap.put("timestamp", Long.valueOf(s.timestamp));
            rawSampleViews.add(sampleMap);
        }

        double latSpan = maxLat - minLat;
        double lngSpan = maxLng - minLng;
        double latPad = latSpan > 1e-6 ? latSpan * 0.1 : MIN_BBOX_PAD_DEGREES;
        double lngPad = lngSpan > 1e-6 ? lngSpan * 0.1 : MIN_BBOX_PAD_DEGREES;

        double boxMinLat = Math.max(-90.0, minLat - latPad);
        double boxMaxLat = Math.min(90.0, maxLat + latPad);
        double boxMinLng = Math.max(-180.0, minLng - lngPad);
        double boxMaxLng = Math.min(180.0, maxLng + lngPad);

        double cellLatStep = (boxMaxLat - boxMinLat) / resolvedGrid;
        double cellLngStep = (boxMaxLng - boxMinLng) / resolvedGrid;

        List<V15Models.SpatialHeatmapCell> cells = new ArrayList<>(resolvedGrid * resolvedGrid);
        for (int row = 0; row < resolvedGrid; row++) {
            double cellLat = boxMinLat + (row + 0.5) * cellLatStep;
            for (int col = 0; col < resolvedGrid; col++) {
                double cellLng = boxMinLng + (col + 0.5) * cellLngStep;

                double exactSum = 0.0;
                int exactCount = 0;
                double weightedSum = 0.0;
                double weightSum = 0.0;

                for (GeoSample s : samples) {
                    double distMeters = GeoUtils.haversineMeters(cellLat, cellLng, s.lat, s.lng);
                    if (distMeters < EXACT_HIT_EPSILON_METERS) {
                        exactSum += s.value;
                        exactCount++;
                    } else if (exactCount == 0) {
                        double weight = 1.0 / Math.pow(distMeters, resolvedPower);
                        if (Double.isFinite(weight) && weight > 0.0) {
                            weightedSum += weight * s.value;
                            weightSum += weight;
                        }
                    }
                }

                V15Models.SpatialHeatmapCell cell = new V15Models.SpatialHeatmapCell();
                cell.setRow(row);
                cell.setCol(col);
                cell.setLat(GeoUtils.round6(cellLat));
                cell.setLng(GeoUtils.round6(cellLng));
                if (exactCount > 0) {
                    cell.setValue(LiveCrowdServiceImpl.round4(exactSum / exactCount));
                    cell.setWeightSum(1.0);
                    cell.setSampleCount(exactCount);
                } else if (weightSum > 0.0) {
                    cell.setValue(LiveCrowdServiceImpl.round4(weightedSum / weightSum));
                    cell.setWeightSum(weightSum);
                    cell.setSampleCount(samples.size());
                } else {
                    cell.setValue(LiveCrowdServiceImpl.round4(sumVal / samples.size()));
                    cell.setWeightSum(0.0);
                    cell.setSampleCount(samples.size());
                }
                cells.add(cell);
            }
        }

        resp.setMinLat(GeoUtils.round6(boxMinLat));
        resp.setMaxLat(GeoUtils.round6(boxMaxLat));
        resp.setMinLng(GeoUtils.round6(boxMinLng));
        resp.setMaxLng(GeoUtils.round6(boxMaxLng));
        resp.setMinValue(LiveCrowdServiceImpl.round4(minVal));
        resp.setMaxValue(LiveCrowdServiceImpl.round4(maxVal));
        resp.setMeanValue(LiveCrowdServiceImpl.round4(sumVal / samples.size()));
        resp.setCells(cells);
        resp.setSamples(rawSampleViews);
        return resp;
    }

    /**
     * Pure IDW helper exposed for direct deterministic verification of exact-hit &amp; distance-decay behavior.
     *
     * @param targetLat target latitude
     * @param targetLng target longitude
     * @param points    list of {@code [lat, lng, value]} arrays
     * @param power     IDW decay exponent
     * @return interpolated value
     */
    public static double interpolatePoint(
            double targetLat,
            double targetLng,
            List<double[]> points,
            double power) {
        if (points == null || points.isEmpty()) {
            return 0.0;
        }
        double exactSum = 0.0;
        int exactCount = 0;
        double weightedSum = 0.0;
        double weightSum = 0.0;
        for (double[] p : points) {
            double dist = GeoUtils.haversineMeters(targetLat, targetLng, p[0], p[1]);
            if (dist < EXACT_HIT_EPSILON_METERS) {
                exactSum += p[2];
                exactCount++;
            } else if (exactCount == 0) {
                double w = 1.0 / Math.pow(dist, power);
                if (Double.isFinite(w) && w > 0.0) {
                    weightedSum += w * p[2];
                    weightSum += w;
                }
            }
        }
        if (exactCount > 0) {
            return exactSum / exactCount;
        }
        return weightSum > 0.0 ? (weightedSum / weightSum) : 0.0;
    }

    private List<GeoSample> collectSamples(String metric, String campaignId) {
        Map<String, LiveTaskView> tasksById = new LinkedHashMap<>();
        List<TaskSubmission> submissions;

        String cleanCampaign = (campaignId == null || campaignId.trim().isEmpty()) ? null : campaignId.trim();
        String activeCampaignId = liveCrowdService.getActiveCampaignId();

        if (cleanCampaign != null && !"current".equalsIgnoreCase(cleanCampaign)
                && !cleanCampaign.equals(activeCampaignId)) {
            Optional<CampaignDetail> archivedOpt = stateStore.findCampaign(cleanCampaign);
            if (!archivedOpt.isPresent() || archivedOpt.get().getSnapshot() == null) {
                return new ArrayList<>();
            }
            if (archivedOpt.get().getSnapshot().getTasks() != null) {
                for (LiveTaskView t : archivedOpt.get().getSnapshot().getTasks()) {
                    if (t != null && t.getId() != null) {
                        tasksById.put(t.getId(), t);
                    }
                }
            }
            submissions = new ArrayList<>();
            if (archivedOpt.get().getSnapshot().getTasks() != null) {
                for (LiveTaskView t : archivedOpt.get().getSnapshot().getTasks()) {
                    if (t != null && t.getSubmissions() != null) {
                        submissions.addAll(t.getSubmissions());
                    }
                }
            }
        } else {
            for (LiveTaskView t : liveCrowdService.listTasks()) {
                if (t != null && t.getId() != null) {
                    tasksById.put(t.getId(), t);
                }
            }
            submissions = liveCrowdService.listAllSubmissionsSnapshot();
        }

        List<GeoSample> samples = new ArrayList<>();
        for (TaskSubmission sub : submissions) {
            if (sub == null) {
                continue;
            }
            if (SubmissionReviewStatus.REJECTED.name().equalsIgnoreCase(sub.getReviewStatus())) {
                continue;
            }
            LiveTaskView parentTask = sub.getTaskId() != null ? tasksById.get(sub.getTaskId()) : null;
            Double lat = GeoUtils.isValidLatLng(sub.getSubmittedLat(), sub.getSubmittedLng())
                    ? sub.getSubmittedLat()
                    : (parentTask != null ? parentTask.getLatitude() : null);
            Double lng = GeoUtils.isValidLatLng(sub.getSubmittedLat(), sub.getSubmittedLng())
                    ? sub.getSubmittedLng()
                    : (parentTask != null ? parentTask.getLongitude() : null);
            if (!GeoUtils.isValidLatLng(lat, lng)) {
                continue;
            }

            Double val = extractMetricValue(sub, metric);
            if (val == null || !Double.isFinite(val.doubleValue())) {
                continue;
            }
            samples.add(new GeoSample(
                    lat.doubleValue(),
                    lng.doubleValue(),
                    val.doubleValue(),
                    sub.getTaskId(),
                    sub.getSubmissionId(),
                    sub.getParticipantId(),
                    sub.getTimestamp()
            ));
        }
        return samples;
    }

    private static Double extractMetricValue(TaskSubmission sub, String metric) {
        String lower = metric.toLowerCase(Locale.ROOT);
        boolean isDefaultNumeric = "numeric".equals(lower) || "value".equals(lower) || "default".equals(lower);
        if (isDefaultNumeric) {
            if (sub.getNumericValue() != null && Double.isFinite(sub.getNumericValue().doubleValue())) {
                return sub.getNumericValue();
            }
            Double fromSensor = firstFiniteNumeric(sub.getSensorReadings());
            if (fromSensor != null) {
                return fromSensor;
            }
            return firstFiniteNumeric(sub.getFormAnswers());
        }

        List<String> keysToTry = resolveMetricKeys(metric);
        for (String key : keysToTry) {
            Double fromSensor = lookupFiniteNumeric(sub.getSensorReadings(), key);
            if (fromSensor != null) {
                return fromSensor;
            }
            Double fromForm = lookupFiniteNumeric(sub.getFormAnswers(), key);
            if (fromForm != null) {
                return fromForm;
            }
        }
        return null;
    }

    private static List<String> resolveMetricKeys(String metric) {
        List<String> keys = new ArrayList<>();
        keys.add(metric);
        for (String[] group : METRIC_ALIAS_GROUPS) {
            boolean match = false;
            for (String candidate : group) {
                if (candidate.equalsIgnoreCase(metric)) {
                    match = true;
                    break;
                }
            }
            if (match) {
                for (String alias : group) {
                    if (!alias.equalsIgnoreCase(metric)) {
                        keys.add(alias);
                    }
                }
                break;
            }
        }
        return keys;
    }

    private static Double lookupFiniteNumeric(Map<String, Object> map, String key) {
        if (map == null || map.isEmpty() || key == null) {
            return null;
        }
        if (map.containsKey(key)) {
            Double parsed = toFiniteDouble(map.get(key));
            if (parsed != null) {
                return parsed;
            }
        }
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(key)) {
                Double parsed = toFiniteDouble(entry.getValue());
                if (parsed != null) {
                    return parsed;
                }
            }
        }
        return null;
    }

    private static Double firstFiniteNumeric(Map<String, Object> map) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        for (Object val : map.values()) {
            Double parsed = toFiniteDouble(val);
            if (parsed != null) {
                return parsed;
            }
        }
        return null;
    }

    private static Double toFiniteDouble(Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof Number) {
            double d = ((Number) val).doubleValue();
            return Double.isFinite(d) ? Double.valueOf(d) : null;
        }
        if (val instanceof String) {
            String trimmed = ((String) val).trim();
            if (trimmed.isEmpty()) {
                return null;
            }
            try {
                double d = Double.parseDouble(trimmed);
                return Double.isFinite(d) ? Double.valueOf(d) : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static final class GeoSample {
        final double lat;
        final double lng;
        final double value;
        final String taskId;
        final String submissionId;
        final String participantId;
        final long timestamp;

        GeoSample(
                double lat,
                double lng,
                double value,
                String taskId,
                String submissionId,
                String participantId,
                long timestamp) {
            this.lat = lat;
            this.lng = lng;
            this.value = value;
            this.taskId = taskId;
            this.submissionId = submissionId;
            this.participantId = participantId;
            this.timestamp = timestamp;
        }
    }
}
