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
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmissionReviewStatus;
import cn.crowdos.server.model.V15Models;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;

/**
 * IRM (Integrated Resource Management) service for CrowdOS v1.5.0:
 * discovers and applies cross-task reusable sensing data from nearby verified submissions,
 * and clusters open spatial tasks into opportunistic greedy nearest-neighbor TSP route bundles
 * for 1-tap worker claiming.
 */
@Service
public class TaskBundlingAndReuseService {

    public static final double DEFAULT_REUSE_DISTANCE_METERS = 200.0;
    public static final double DEFAULT_REUSE_AGE_MINUTES = 180.0;
    public static final double DEFAULT_BUNDLE_DISTANCE_METERS = 1500.0;
    public static final int DEFAULT_MAX_BUNDLE_SIZE = 5;
    private static final double GRID_METERS_PER_UNIT = 25.0;

    private final LiveCrowdServiceImpl liveCrowdService;
    private final RuntimeStateStore stateStore;

    @Autowired
    public TaskBundlingAndReuseService(
            LiveCrowdServiceImpl liveCrowdService,
            RuntimeStateStore stateStore) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
        this.stateStore = Objects.requireNonNull(stateStore, "stateStore must not be null");
    }

    /**
     * Scans verified submissions on other tasks within {@code maxDistanceMeters} and
     * {@code maxAgeMinutes}, returning ranked candidates sorted by spatial proximity and freshness.
     *
     * @param taskId            target task identifier
     * @param maxDistanceMeters spatial distance threshold in meters (default 200)
     * @param maxAgeMinutes     temporal freshness threshold in minutes (default 180)
     * @return ranked list of reusable data candidates
     */
    public List<V15Models.ReusableDataCandidate> findReusableData(
            String taskId,
            Double maxDistanceMeters,
            Double maxAgeMinutes) {
        LiveTaskView targetTask = liveCrowdService.getTask(taskId);
        double maxDist = (maxDistanceMeters != null && Double.isFinite(maxDistanceMeters.doubleValue())
                && maxDistanceMeters.doubleValue() > 0.0)
                ? Math.min(50_000.0, maxDistanceMeters.doubleValue())
                : DEFAULT_REUSE_DISTANCE_METERS;
        double maxAge = (maxAgeMinutes != null && Double.isFinite(maxAgeMinutes.doubleValue())
                && maxAgeMinutes.doubleValue() > 0.0)
                ? Math.min(43_200.0, maxAgeMinutes.doubleValue())
                : DEFAULT_REUSE_AGE_MINUTES;

        Map<String, LiveTaskView> tasksById = indexLiveTasks();
        List<TaskSubmission> allSubs = liveCrowdService.listAllSubmissionsSnapshot();
        long now = System.currentTimeMillis();
        boolean targetHasGeo = GeoUtils.isValidLatLng(targetTask.getLatitude(), targetTask.getLongitude());

        List<V15Models.ReusableDataCandidate> candidates = new ArrayList<>();
        for (TaskSubmission sub : allSubs) {
            if (sub == null || sub.getTaskId() == null || targetTask.getId().equals(sub.getTaskId())) {
                continue;
            }
            String reviewStatus = sub.getReviewStatus();
            if (!SubmissionReviewStatus.APPROVED.name().equalsIgnoreCase(reviewStatus)
                    && !SubmissionReviewStatus.AUTO_ACCEPTED.name().equalsIgnoreCase(reviewStatus)) {
                continue;
            }
            if (sub.getAntiCheatFlags() != null && sub.getAntiCheatFlags().contains("DUPLICATE_IMAGE")) {
                continue;
            }

            double ageMinutes = Math.max(0.0, (now - sub.getTimestamp()) / 60_000.0);
            if (ageMinutes > maxAge) {
                continue;
            }

            LiveTaskView sourceTask = tasksById.get(sub.getTaskId());
            Double srcLat = GeoUtils.isValidLatLng(sub.getSubmittedLat(), sub.getSubmittedLng())
                    ? sub.getSubmittedLat()
                    : (sourceTask != null ? sourceTask.getLatitude() : null);
            Double srcLng = GeoUtils.isValidLatLng(sub.getSubmittedLat(), sub.getSubmittedLng())
                    ? sub.getSubmittedLng()
                    : (sourceTask != null ? sourceTask.getLongitude() : null);

            double distMeters;
            if (targetHasGeo && GeoUtils.isValidLatLng(srcLat, srcLng)) {
                distMeters = GeoUtils.haversineMeters(
                        targetTask.getLatitude().doubleValue(),
                        targetTask.getLongitude().doubleValue(),
                        srcLat.doubleValue(),
                        srcLng.doubleValue()
                );
            } else {
                double sx = sub.getSubmittedX() != null
                        ? sub.getSubmittedX().doubleValue()
                        : (sourceTask != null ? sourceTask.getX() : Double.NaN);
                double sy = sub.getSubmittedY() != null
                        ? sub.getSubmittedY().doubleValue()
                        : (sourceTask != null ? sourceTask.getY() : Double.NaN);
                if (!Double.isFinite(sx) || !Double.isFinite(sy)) {
                    continue;
                }
                double dx = targetTask.getX() - sx;
                double dy = targetTask.getY() - sy;
                distMeters = Math.hypot(dx, dy) * GRID_METERS_PER_UNIT;
            }

            if (distMeters > maxDist) {
                continue;
            }

            V15Models.ReusableDataCandidate cand = new V15Models.ReusableDataCandidate();
            cand.setSourceTaskId(sub.getTaskId());
            cand.setSourceTaskTitle(sourceTask != null ? sourceTask.getTitle() : sub.getTaskId());
            cand.setSourceSubmissionId(sub.getSubmissionId());
            cand.setParticipantId(sub.getParticipantId());
            cand.setDistanceMeters(GeoUtils.round2(distMeters));
            cand.setAgeMinutes(GeoUtils.round2(ageMinutes));
            cand.setReviewStatus(reviewStatus);
            cand.setNumericValue(sub.getNumericValue());
            cand.setCategoryValue(sub.getCategoryValue());
            cand.setPayload(sub.getPayload());
            cand.setMediaId(sub.getMediaId());
            cand.setFormAnswers(sub.getFormAnswers());
            cand.setSensorReadings(sub.getSensorReadings());
            cand.setAiReviewScore(sub.getAiReviewScore());
            candidates.add(cand);
        }

        candidates.sort(Comparator
                .comparingDouble(V15Models.ReusableDataCandidate::getDistanceMeters)
                .thenComparingDouble(V15Models.ReusableDataCandidate::getAgeMinutes));
        return candidates;
    }

    /**
     * Reuses an approved/auto-accepted source submission onto {@code taskId}.
     *
     * @param taskId  target task identifier
     * @param request source task &amp; submission selection
     * @return submission acknowledgement for the newly created reused submission
     */
    public SubmissionAckResponse reuseData(String taskId, V15Models.ReuseDataRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("ReuseDataRequest must not be null");
        }
        return liveCrowdService.applyReusedSubmission(
                taskId,
                request.getSourceTaskId(),
                request.getSourceSubmissionId(),
                request.getNote()
        );
    }

    /**
     * Clusters open/ready unbundled WGS84 tasks within {@code maxDistanceMeters} into greedy
     * nearest-neighbor TSP route bundles, persists each bundle, tags child tasks with
     * {@code bundleId}, and emits {@code BUNDLE_CREATED}.
     *
     * @param request optional auto-bundling constraints
     * @return newly created task bundles
     */
    public List<V15Models.TaskBundleRecord> autoGenerateBundles(V15Models.AutoBundleRequest request) {
        V15Models.AutoBundleRequest effective = request != null ? request : new V15Models.AutoBundleRequest();
        int maxBundleSize = effective.getMaxBundleSize() != null
                ? Math.max(2, Math.min(20, effective.getMaxBundleSize().intValue()))
                : DEFAULT_MAX_BUNDLE_SIZE;
        double maxDistMeters = (effective.getMaxDistanceMeters() != null
                && Double.isFinite(effective.getMaxDistanceMeters().doubleValue())
                && effective.getMaxDistanceMeters().doubleValue() > 0.0)
                ? Math.max(50.0, Math.min(50_000.0, effective.getMaxDistanceMeters().doubleValue()))
                : DEFAULT_BUNDLE_DISTANCE_METERS;
        String namePrefix = (effective.getNamePrefix() != null && !effective.getNamePrefix().trim().isEmpty())
                ? effective.getNamePrefix().trim()
                : "Route Bundle";

        List<LiveTaskView> unvisited = new ArrayList<>();
        for (LiveTaskView task : liveCrowdService.listTasks()) {
            if (task == null) {
                continue;
            }
            if (!"READY".equalsIgnoreCase(task.getStatus())) {
                continue;
            }
            if (!task.isOpenForClaim()) {
                continue;
            }
            if (task.getBundleId() != null && !task.getBundleId().trim().isEmpty()) {
                continue;
            }
            if (!GeoUtils.isValidLatLng(task.getLatitude(), task.getLongitude())) {
                continue;
            }
            unvisited.add(task);
        }

        unvisited.sort(Comparator.comparingLong(LiveTaskView::getCreatedAt)
                .thenComparing(t -> t.getId() == null ? "" : t.getId()));

        List<V15Models.TaskBundleRecord> createdBundles = new ArrayList<>();
        int bundleIndex = stateStore.listTaskBundles(null, null).size() + 1;
        String campaignId = liveCrowdService.getActiveCampaignId();

        while (unvisited.size() >= 2) {
            LiveTaskView seed = unvisited.remove(0);
            List<LiveTaskView> ordered = new ArrayList<>();
            List<Double> legDistances = new ArrayList<>();
            ordered.add(seed);
            legDistances.add(Double.valueOf(0.0));

            LiveTaskView current = seed;
            while (ordered.size() < maxBundleSize && !unvisited.isEmpty()) {
                int bestIdx = -1;
                double bestDist = Double.MAX_VALUE;
                for (int i = 0; i < unvisited.size(); i++) {
                    LiveTaskView cand = unvisited.get(i);
                    double d = GeoUtils.haversineMeters(
                            current.getLatitude().doubleValue(),
                            current.getLongitude().doubleValue(),
                            cand.getLatitude().doubleValue(),
                            cand.getLongitude().doubleValue()
                    );
                    if (d <= maxDistMeters && d < bestDist) {
                        bestDist = d;
                        bestIdx = i;
                    }
                }
                if (bestIdx < 0) {
                    break;
                }
                LiveTaskView next = unvisited.remove(bestIdx);
                ordered.add(next);
                legDistances.add(Double.valueOf(bestDist));
                current = next;
            }

            if (ordered.size() < 2) {
                continue;
            }

            String bundleId = "BND-"
                    + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(Locale.ROOT);
            List<String> taskIds = new ArrayList<>(ordered.size());
            List<V15Models.BundleStopView> stops = new ArrayList<>(ordered.size());
            double totalReward = 0.0;
            double totalRouteMeters = 0.0;

            for (int i = 0; i < ordered.size(); i++) {
                LiveTaskView t = ordered.get(i);
                double leg = legDistances.get(i).doubleValue();
                taskIds.add(t.getId());
                totalReward += t.getRewardPool();
                totalRouteMeters += leg;

                V15Models.BundleStopView stop = new V15Models.BundleStopView();
                stop.setOrder(i + 1);
                stop.setTaskId(t.getId());
                stop.setTitle(t.getTitle());
                stop.setLatitude(t.getLatitude());
                stop.setLongitude(t.getLongitude());
                stop.setRewardPool(t.getRewardPool());
                stop.setDistanceFromPrevMeters(GeoUtils.round2(leg));
                stop.setStatus(t.getStatus());
                stops.add(stop);
            }

            V15Models.TaskBundleRecord bundle = new V15Models.TaskBundleRecord();
            bundle.setBundleId(bundleId);
            bundle.setCampaignId(campaignId);
            bundle.setName(namePrefix + " #" + bundleIndex++);
            bundle.setTaskIds(taskIds);
            bundle.setOrderedStops(stops);
            bundle.setTotalReward(GeoUtils.round2(totalReward));
            bundle.setEstimatedRouteMeters(GeoUtils.round2(totalRouteMeters));
            bundle.setStatus("OPEN");
            bundle.setCreatedAt(System.currentTimeMillis());

            stateStore.saveTaskBundle(bundle);
            liveCrowdService.assignBundleIdToTasks(taskIds, bundleId);
            createdBundles.add(bundle);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("bundleId", bundleId);
            data.put("name", bundle.getName());
            data.put("taskCount", Integer.valueOf(taskIds.size()));
            data.put("taskIds", taskIds);
            data.put("totalReward", Double.valueOf(bundle.getTotalReward()));
            data.put("estimatedRouteMeters", Double.valueOf(bundle.getEstimatedRouteMeters()));
            liveCrowdService.publishServerEvent(
                    "BUNDLE_CREATED",
                    "Created spatial task bundle " + bundle.getName() + " (" + taskIds.size()
                            + " stops, " + bundle.getEstimatedRouteMeters() + "m)",
                    data
            );
        }

        return createdBundles;
    }

    public List<V15Models.TaskBundleRecord> listBundles(String status, String campaignId) {
        List<V15Models.TaskBundleRecord> stored = stateStore.listTaskBundles(campaignId, status);
        Map<String, LiveTaskView> liveById = indexLiveTasks();
        List<V15Models.TaskBundleRecord> out = new ArrayList<>(stored.size());
        for (V15Models.TaskBundleRecord bundle : stored) {
            out.add(refreshBundleStops(bundle, liveById));
        }
        return out;
    }

    public V15Models.TaskBundleRecord getBundle(String bundleId) {
        V15Models.TaskBundleRecord found = stateStore.findTaskBundle(bundleId)
                .orElseThrow(() -> new NoSuchElementException("Task bundle not found: " + bundleId));
        return refreshBundleStops(found, indexLiveTasks());
    }

    /**
     * Atomically claims all open child tasks in {@code bundleId} for the specified worker,
     * marks the bundle {@code CLAIMED}, and emits {@code BUNDLE_CLAIMED}.
     *
     * @param bundleId bundle identifier
     * @param request  claim request containing {@code participantId}
     * @return updated bundle record
     */
    public V15Models.TaskBundleRecord claimBundle(String bundleId, V15Models.ClaimBundleRequest request) {
        if (request == null || request.getParticipantId() == null || request.getParticipantId().trim().isEmpty()) {
            throw new IllegalArgumentException("participantId must not be null or blank");
        }
        String participantId = request.getParticipantId().trim();
        V15Models.TaskBundleRecord bundle = stateStore.findTaskBundle(bundleId)
                .orElseThrow(() -> new NoSuchElementException("Task bundle not found: " + bundleId));

        if ("CLAIMED".equalsIgnoreCase(bundle.getStatus())
                && bundle.getClaimedByParticipantId() != null
                && !participantId.equals(bundle.getClaimedByParticipantId())) {
            throw new IllegalStateException(
                    "Bundle " + bundleId + " is already claimed by " + bundle.getClaimedByParticipantId()
            );
        }
        if ("COMPLETED".equalsIgnoreCase(bundle.getStatus())) {
            throw new IllegalStateException("Bundle " + bundleId + " is already completed");
        }

        List<LiveTaskView> claimedTasks = liveCrowdService.claimBundleTasksAtomically(
                bundle.getTaskIds(), participantId
        );

        bundle.setStatus("CLAIMED");
        bundle.setClaimedByParticipantId(participantId);
        bundle.setClaimedAt(Long.valueOf(System.currentTimeMillis()));
        V15Models.TaskBundleRecord refreshed = refreshBundleStops(bundle, indexLiveTasks());
        stateStore.saveTaskBundle(refreshed);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("bundleId", refreshed.getBundleId());
        data.put("participantId", participantId);
        data.put("taskIds", refreshed.getTaskIds());
        data.put("claimedTaskCount", Integer.valueOf(claimedTasks.size()));
        data.put("totalReward", Double.valueOf(refreshed.getTotalReward()));
        liveCrowdService.publishServerEvent(
                "BUNDLE_CLAIMED",
                "Worker " + participantId + " claimed bundle " + refreshed.getName()
                        + " (" + claimedTasks.size() + " tasks)",
                data
        );

        return refreshed;
    }

    public boolean deleteBundle(String bundleId) {
        boolean deleted = stateStore.deleteTaskBundle(bundleId);
        if (deleted) {
            liveCrowdService.clearBundleIdFromTasks(bundleId);
        }
        return deleted;
    }

    private Map<String, LiveTaskView> indexLiveTasks() {
        Map<String, LiveTaskView> map = new LinkedHashMap<>();
        for (LiveTaskView t : liveCrowdService.listTasks()) {
            if (t != null && t.getId() != null) {
                map.put(t.getId(), t);
            }
        }
        return map;
    }

    private V15Models.TaskBundleRecord refreshBundleStops(
            V15Models.TaskBundleRecord source,
            Map<String, LiveTaskView> liveById) {
        V15Models.TaskBundleRecord copy = new V15Models.TaskBundleRecord(source);
        boolean allCompleted = !copy.getOrderedStops().isEmpty();
        for (V15Models.BundleStopView stop : copy.getOrderedStops()) {
            if (stop == null) {
                continue;
            }
            LiveTaskView live = liveById.get(stop.getTaskId());
            if (live != null) {
                stop.setStatus(live.getStatus());
                stop.setTitle(live.getTitle());
                stop.setRewardPool(live.getRewardPool());
                if (!"COMPLETED".equalsIgnoreCase(live.getStatus())) {
                    allCompleted = false;
                }
            } else {
                allCompleted = false;
            }
        }
        if (allCompleted && !"COMPLETED".equalsIgnoreCase(copy.getStatus())) {
            copy.setStatus("COMPLETED");
        }
        return copy;
    }
}
