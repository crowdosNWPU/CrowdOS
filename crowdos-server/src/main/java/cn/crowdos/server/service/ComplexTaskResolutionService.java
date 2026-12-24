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

import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.InvalidConstraintException;
import cn.crowdos.kernel.constraint.SpatioPolygon;
import cn.crowdos.server.model.CampaignDetail;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.V15Models;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * TRAF (Task Resolution and Assignment Framework) service for CrowdOS v1.5.0:
 * decomposes complex spatial polygons (via kernel {@link SpatioPolygon}) and polyline routes
 * (via Haversine distance interpolation) into manageable spatial child tasks, tracks live
 * group coverage, and executes periodic patrol task schedules.
 */
@Service
public class ComplexTaskResolutionService {

    public static final int MAX_DECOMPOSED_TASKS = 64;
    public static final int DEFAULT_GRID_DIM = 3;
    public static final double DEFAULT_SEGMENT_LENGTH_METERS = 200.0;
    public static final double DEFAULT_REWARD_PER_TASK = 20.0;
    public static final int DEFAULT_SCHEDULE_INTERVAL_MINUTES = 60;

    private static final Logger LOGGER = LoggerFactory.getLogger(ComplexTaskResolutionService.class);

    private final LiveCrowdServiceImpl liveCrowdService;
    private final RuntimeStateStore stateStore;
    private final ObjectMapper objectMapper;

    @Autowired
    public ComplexTaskResolutionService(
            LiveCrowdServiceImpl liveCrowdService,
            RuntimeStateStore stateStore,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        this(
                liveCrowdService,
                stateStore,
                objectMapperProvider == null ? null : objectMapperProvider.getIfAvailable()
        );
    }

    public ComplexTaskResolutionService(
            LiveCrowdServiceImpl liveCrowdService,
            RuntimeStateStore stateStore,
            ObjectMapper objectMapper) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
        this.stateStore = Objects.requireNonNull(stateStore, "stateStore must not be null");
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
    }

    /**
     * Decomposes a WGS84 polygon region into grid cells whose centers fall inside the polygon
     * using kernel {@link SpatioPolygon}, creating child {@link LiveTaskView}s and a persisted
     * {@link V15Models.TaskGroupRecord}.
     *
     * @param request polygon decomposition specification
     * @return created group metadata and generated child tasks
     */
    public V15Models.DecomposeTaskResponse decomposePolygon(V15Models.PolygonDecomposeRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("PolygonDecomposeRequest must not be null");
        }
        List<V15Models.GeoPointDto> vertices = sanitizePolygonVertices(request.getVertices());
        if (vertices.size() < 3) {
            throw new IllegalArgumentException("Polygon decomposition requires at least 3 valid WGS84 vertices");
        }

        List<Coordinate> kernelPolygon = new ArrayList<>(vertices.size());
        for (V15Models.GeoPointDto pt : vertices) {
            kernelPolygon.add(new Coordinate(pt.getLng(), pt.getLat()));
        }

        SpatioPolygon spatioPolygon;
        try {
            spatioPolygon = new SpatioPolygon(kernelPolygon);
        } catch (InvalidConstraintException ex) {
            throw new IllegalArgumentException("Invalid polygon geometry: " + ex.getMessage(), ex);
        }

        int gridCols = clampInt(request.getGridCols() != null ? request.getGridCols().intValue() : DEFAULT_GRID_DIM, 1, 8);
        int gridRows = clampInt(request.getGridRows() != null ? request.getGridRows().intValue() : gridCols, 1, 8);

        List<CellTarget> cellTargets = new ArrayList<>();
        if (gridCols == gridRows) {
            try {
                List<Constraint> subPolygons = spatioPolygon.ComputeSubPolygon(kernelPolygon, gridCols);
                for (Constraint c : subPolygons) {
                    if (cellTargets.size() >= MAX_DECOMPOSED_TASKS) {
                        break;
                    }
                    if (c instanceof SpatioPolygon) {
                        List<Coordinate> subVerts = ((SpatioPolygon) c).getPolygon();
                        cellTargets.add(extractCellTarget(subVerts));
                    }
                }
            } catch (InvalidConstraintException ex) {
                throw new IllegalArgumentException("Failed to decompose polygon via SpatioPolygon: " + ex.getMessage(), ex);
            }
        } else {
            double minLng = Double.MAX_VALUE;
            double maxLng = -Double.MAX_VALUE;
            double minLat = Double.MAX_VALUE;
            double maxLat = -Double.MAX_VALUE;
            for (Coordinate c : kernelPolygon) {
                if (c.getLongitude() < minLng) minLng = c.getLongitude();
                if (c.getLongitude() > maxLng) maxLng = c.getLongitude();
                if (c.getLatitude() < minLat) minLat = c.getLatitude();
                if (c.getLatitude() > maxLat) maxLat = c.getLatitude();
            }
            if (maxLng > minLng && maxLat > minLat) {
                double lngStep = (maxLng - minLng) / gridCols;
                double latStep = (maxLat - minLat) / gridRows;
                for (int col = 0; col < gridCols && cellTargets.size() < MAX_DECOMPOSED_TASKS; col++) {
                    double x0 = minLng + col * lngStep;
                    double x1 = (col == gridCols - 1) ? maxLng : (minLng + (col + 1) * lngStep);
                    double cx = (x0 + x1) * 0.5;
                    for (int row = 0; row < gridRows && cellTargets.size() < MAX_DECOMPOSED_TASKS; row++) {
                        double y0 = minLat + row * latStep;
                        double y1 = (row == gridRows - 1) ? maxLat : (minLat + (row + 1) * latStep);
                        double cy = (y0 + y1) * 0.5;
                        Coordinate center = new Coordinate(cx, cy);
                        if (SpatioPolygon.PointInPolygon(center, kernelPolygon)) {
                            double halfDiag = GeoUtils.haversineMeters(y0, x0, y1, x1) * 0.5;
                            cellTargets.add(new CellTarget(cy, cx, halfDiag));
                        }
                    }
                }
            }
        }

        // Fallback to polygon centroid if a very thin polygon missed every grid cell center
        if (cellTargets.isEmpty()) {
            double sumLat = 0.0;
            double sumLng = 0.0;
            for (V15Models.GeoPointDto v : vertices) {
                sumLat += v.getLat();
                sumLng += v.getLng();
            }
            cellTargets.add(new CellTarget(
                    sumLat / vertices.size(),
                    sumLng / vertices.size(),
                    GeoUtils.DEFAULT_GEOFENCE_METERS
            ));
        }

        String groupId = generateId("GRP");
        String baseTitle = (request.getTitle() == null || request.getTitle().trim().isEmpty())
                ? ("Polygon Area " + groupId)
                : request.getTitle().trim();
        double rewardPerTask = (request.getRewardPerTask() != null && Double.isFinite(request.getRewardPerTask().doubleValue())
                && request.getRewardPerTask().doubleValue() >= 0.0)
                ? request.getRewardPerTask().doubleValue()
                : DEFAULT_REWARD_PER_TASK;
        int minSubmissions = (request.getMinSubmissions() != null && request.getMinSubmissions().intValue() >= 1)
                ? request.getMinSubmissions().intValue()
                : 1;

        List<LiveTaskView> createdTasks = new ArrayList<>(cellTargets.size());
        List<String> childTaskIds = new ArrayList<>(cellTargets.size());
        for (int i = 0; i < cellTargets.size(); i++) {
            CellTarget cell = cellTargets.get(i);
            CreateTaskRequest childReq = new CreateTaskRequest();
            childReq.setTitle(baseTitle + " [#" + (i + 1) + "]");
            childReq.setDescription(request.getDescription());
            childReq.setLatitude(Double.valueOf(GeoUtils.round6(cell.lat)));
            childReq.setLongitude(Double.valueOf(GeoUtils.round6(cell.lng)));
            childReq.setCoordinateMode("GEO");
            double resolvedFence = request.getGeofenceMeters() != null
                    ? GeoUtils.normalizeGeofenceMeters(request.getGeofenceMeters())
                    : GeoUtils.normalizeGeofenceMeters(Double.valueOf(Math.max(25.0, cell.suggestedRadiusMeters)));
            childReq.setGeofenceMeters(Double.valueOf(resolvedFence));
            childReq.setRewardPool(Double.valueOf(rewardPerTask));
            childReq.setMinSubmissions(Integer.valueOf(minSubmissions));
            childReq.setVerificationMode(request.getVerificationMode());
            childReq.setFormTemplateId(request.getFormTemplateId());
            childReq.setRequiredSkills(request.getRequiredSkills());
            childReq.setSlaMinutes(request.getSlaMinutes());
            childReq.setOpenForClaim(request.getOpenForClaim() != null ? request.getOpenForClaim() : Boolean.TRUE);
            childReq.setRequireWatermark(request.getRequireWatermark());
            childReq.setParentTaskId(groupId);
            childReq.setGroupId(groupId);
            childReq.setGroupType("POLYGON_AREA");

            LiveTaskView created = liveCrowdService.createTask(childReq);
            createdTasks.add(created);
            childTaskIds.add(created.getId());
        }

        Map<String, Object> geom = new LinkedHashMap<>();
        geom.put("type", "Polygon");
        geom.put("vertices", vertices);
        geom.put("gridCols", Integer.valueOf(gridCols));
        geom.put("gridRows", Integer.valueOf(gridRows));

        V15Models.TaskGroupRecord group = new V15Models.TaskGroupRecord();
        group.setGroupId(groupId);
        group.setCampaignId(liveCrowdService.getActiveCampaignId());
        group.setName(baseTitle);
        group.setDescription(request.getDescription());
        group.setGroupType("POLYGON_AREA");
        group.setGeometryJson(toJsonSafe(geom));
        group.setChildTaskIds(childTaskIds);
        group.setTotalTasks(childTaskIds.size());
        group.setCompletedTasks(0);
        group.setCoverageRate(0.0);
        group.setCreatedAt(System.currentTimeMillis());

        stateStore.saveTaskGroup(group);
        emitGroupCreatedEvent(group);
        return new V15Models.DecomposeTaskResponse(group, createdTasks);
    }

    /**
     * Decomposes a WGS84 polyline route into evenly spaced spatial child tasks along
     * Haversine distances and persists a {@link V15Models.TaskGroupRecord}.
     *
     * @param request polyline decomposition specification
     * @return created group metadata and generated child tasks
     */
    public V15Models.DecomposeTaskResponse decomposePolyline(V15Models.PolylineDecomposeRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("PolylineDecomposeRequest must not be null");
        }
        List<V15Models.GeoPointDto> waypoints = validateWaypoints(request.getWaypoints());
        if (waypoints.size() < 2) {
            throw new IllegalArgumentException("Polyline decomposition requires at least 2 valid WGS84 waypoints");
        }

        double[] cumulative = new double[waypoints.size()];
        cumulative[0] = 0.0;
        for (int i = 1; i < waypoints.size(); i++) {
            V15Models.GeoPointDto prev = waypoints.get(i - 1);
            V15Models.GeoPointDto curr = waypoints.get(i);
            cumulative[i] = cumulative[i - 1]
                    + GeoUtils.haversineMeters(prev.getLat(), prev.getLng(), curr.getLat(), curr.getLng());
        }
        double totalMeters = cumulative[cumulative.length - 1];

        double segLen = (request.getSegmentLengthMeters() != null
                && Double.isFinite(request.getSegmentLengthMeters().doubleValue())
                && request.getSegmentLengthMeters().doubleValue() > 0.0)
                ? Math.max(10.0, request.getSegmentLengthMeters().doubleValue())
                : DEFAULT_SEGMENT_LENGTH_METERS;
        int maxSegs = (request.getMaxSegments() != null && request.getMaxSegments().intValue() > 0)
                ? Math.min(MAX_DECOMPOSED_TASKS, request.getMaxSegments().intValue())
                : MAX_DECOMPOSED_TASKS;

        int segments;
        if (totalMeters <= 1e-6) {
            segments = 1;
        } else {
            segments = clampInt((int) Math.ceil(totalMeters / segLen), 1, maxSegs);
        }

        double effectiveStep = totalMeters > 1e-6 ? (totalMeters / segments) : segLen;
        List<CellTarget> targets = new ArrayList<>(segments);
        if (totalMeters <= 1e-6) {
            V15Models.GeoPointDto p0 = waypoints.get(0);
            targets.add(new CellTarget(p0.getLat(), p0.getLng(), GeoUtils.DEFAULT_GEOFENCE_METERS));
        } else {
            for (int i = 0; i < segments; i++) {
                double targetDist = (i + 0.5) * effectiveStep;
                double[] latLng = interpolateAlongPolyline(waypoints, cumulative, targetDist);
                targets.add(new CellTarget(latLng[0], latLng[1], Math.max(25.0, effectiveStep * 0.6)));
            }
        }

        String groupId = generateId("GRP");
        String baseTitle = (request.getTitle() == null || request.getTitle().trim().isEmpty())
                ? ("Polyline Route " + groupId)
                : request.getTitle().trim();
        double rewardPerTask = (request.getRewardPerTask() != null && Double.isFinite(request.getRewardPerTask().doubleValue())
                && request.getRewardPerTask().doubleValue() >= 0.0)
                ? request.getRewardPerTask().doubleValue()
                : DEFAULT_REWARD_PER_TASK;
        int minSubmissions = (request.getMinSubmissions() != null && request.getMinSubmissions().intValue() >= 1)
                ? request.getMinSubmissions().intValue()
                : 1;

        List<LiveTaskView> createdTasks = new ArrayList<>(targets.size());
        List<String> childTaskIds = new ArrayList<>(targets.size());
        for (int i = 0; i < targets.size(); i++) {
            CellTarget pt = targets.get(i);
            CreateTaskRequest childReq = new CreateTaskRequest();
            childReq.setTitle(baseTitle + " [S" + (i + 1) + "]");
            childReq.setDescription(request.getDescription());
            childReq.setLatitude(Double.valueOf(GeoUtils.round6(pt.lat)));
            childReq.setLongitude(Double.valueOf(GeoUtils.round6(pt.lng)));
            childReq.setCoordinateMode("GEO");
            double resolvedFence = request.getGeofenceMeters() != null
                    ? GeoUtils.normalizeGeofenceMeters(request.getGeofenceMeters())
                    : GeoUtils.normalizeGeofenceMeters(Double.valueOf(pt.suggestedRadiusMeters));
            childReq.setGeofenceMeters(Double.valueOf(resolvedFence));
            childReq.setRewardPool(Double.valueOf(rewardPerTask));
            childReq.setMinSubmissions(Integer.valueOf(minSubmissions));
            childReq.setVerificationMode(request.getVerificationMode());
            childReq.setFormTemplateId(request.getFormTemplateId());
            childReq.setRequiredSkills(request.getRequiredSkills());
            childReq.setSlaMinutes(request.getSlaMinutes());
            childReq.setOpenForClaim(request.getOpenForClaim() != null ? request.getOpenForClaim() : Boolean.TRUE);
            childReq.setRequireWatermark(request.getRequireWatermark());
            childReq.setParentTaskId(groupId);
            childReq.setGroupId(groupId);
            childReq.setGroupType("POLYLINE_ROUTE");

            LiveTaskView created = liveCrowdService.createTask(childReq);
            createdTasks.add(created);
            childTaskIds.add(created.getId());
        }

        Map<String, Object> geom = new LinkedHashMap<>();
        geom.put("type", "LineString");
        geom.put("waypoints", waypoints);
        geom.put("totalMeters", Double.valueOf(GeoUtils.round2(totalMeters)));
        geom.put("segmentLengthMeters", Double.valueOf(GeoUtils.round2(effectiveStep)));

        V15Models.TaskGroupRecord group = new V15Models.TaskGroupRecord();
        group.setGroupId(groupId);
        group.setCampaignId(liveCrowdService.getActiveCampaignId());
        group.setName(baseTitle);
        group.setDescription(request.getDescription());
        group.setGroupType("POLYLINE_ROUTE");
        group.setGeometryJson(toJsonSafe(geom));
        group.setChildTaskIds(childTaskIds);
        group.setTotalTasks(childTaskIds.size());
        group.setCompletedTasks(0);
        group.setCoverageRate(0.0);
        group.setCreatedAt(System.currentTimeMillis());

        stateStore.saveTaskGroup(group);
        emitGroupCreatedEvent(group);
        return new V15Models.DecomposeTaskResponse(group, createdTasks);
    }

    /**
     * Lists persisted task groups with dynamically recomputed live completion coverage.
     *
     * @param campaignId optional campaign filter
     * @return refreshed list of task groups
     */
    public List<V15Models.TaskGroupRecord> listTaskGroups(String campaignId) {
        List<V15Models.TaskGroupRecord> stored = stateStore.listTaskGroups(campaignId);
        Map<String, LiveTaskView> liveById = indexLiveTasks();
        List<V15Models.TaskGroupRecord> out = new ArrayList<>(stored.size());
        for (V15Models.TaskGroupRecord group : stored) {
            out.add(refreshGroupCoverage(group, liveById));
        }
        return out;
    }

    /**
     * Retrieves a single task group by identifier with dynamically recomputed coverage.
     *
     * @param groupId task group identifier
     * @return refreshed task group record
     */
    public V15Models.TaskGroupRecord getTaskGroup(String groupId) {
        V15Models.TaskGroupRecord found = stateStore.findTaskGroup(groupId)
                .orElseThrow(() -> new NoSuchElementException("Task group not found: " + groupId));
        return refreshGroupCoverage(found, indexLiveTasks());
    }

    /**
     * Deletes a persisted task group record.
     *
     * @param groupId task group identifier
     * @return {@code true} if deleted
     */
    public boolean deleteTaskGroup(String groupId) {
        return stateStore.deleteTaskGroup(groupId);
    }

    // -------------------------------------------------------------------------
    // Periodic Patrol Schedules
    // -------------------------------------------------------------------------

    public List<V15Models.TaskScheduleRecord> listSchedules(String campaignId) {
        return stateStore.listTaskSchedules(campaignId);
    }

    public V15Models.TaskScheduleRecord createSchedule(V15Models.CreateScheduleRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("CreateScheduleRequest must not be null");
        }
        if (request.getName() == null || request.getName().trim().isEmpty()) {
            throw new IllegalArgumentException("Schedule name must not be blank");
        }
        if (request.getTaskTemplate() == null
                && request.getPolygonRequest() == null
                && request.getPolylineRequest() == null) {
            throw new IllegalArgumentException(
                    "Schedule must specify taskTemplate, polygonRequest, or polylineRequest"
            );
        }

        int intervalMinutes = request.getIntervalMinutes() != null
                ? clampInt(request.getIntervalMinutes().intValue(), 1, 43_200)
                : DEFAULT_SCHEDULE_INTERVAL_MINUTES;
        boolean enabled = request.getEnabled() == null || request.getEnabled().booleanValue();
        long now = System.currentTimeMillis();

        V15Models.TaskScheduleRecord rec = new V15Models.TaskScheduleRecord();
        rec.setScheduleId(generateId("SCH"));
        rec.setCampaignId(liveCrowdService.getActiveCampaignId());
        rec.setName(request.getName().trim());
        rec.setDescription(request.getDescription());
        rec.setIntervalMinutes(intervalMinutes);
        rec.setEnabled(enabled);
        rec.setTaskTemplate(request.getTaskTemplate());
        rec.setPolygonRequest(request.getPolygonRequest());
        rec.setPolylineRequest(request.getPolylineRequest());
        rec.setRunCount(0);
        rec.setCreatedAt(now);
        rec.setNextRunAt(enabled ? Long.valueOf(now + intervalMinutes * 60_000L) : null);

        stateStore.saveTaskSchedule(rec);
        return rec;
    }

    public V15Models.TaskScheduleRecord updateSchedule(
            String scheduleId,
            V15Models.CreateScheduleRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Schedule update request must not be null");
        }
        V15Models.TaskScheduleRecord rec = stateStore.findTaskSchedule(scheduleId)
                .orElseThrow(() -> new NoSuchElementException("Task schedule not found: " + scheduleId));

        if (request.getName() != null && !request.getName().trim().isEmpty()) {
            rec.setName(request.getName().trim());
        }
        if (request.getDescription() != null) {
            rec.setDescription(request.getDescription());
        }
        if (request.getIntervalMinutes() != null) {
            rec.setIntervalMinutes(clampInt(request.getIntervalMinutes().intValue(), 1, 43_200));
        }
        if (request.getTaskTemplate() != null) {
            rec.setTaskTemplate(request.getTaskTemplate());
        }
        if (request.getPolygonRequest() != null) {
            rec.setPolygonRequest(request.getPolygonRequest());
        }
        if (request.getPolylineRequest() != null) {
            rec.setPolylineRequest(request.getPolylineRequest());
        }
        if (request.getEnabled() != null) {
            rec.setEnabled(request.getEnabled().booleanValue());
        }
        long now = System.currentTimeMillis();
        if (rec.isEnabled()) {
            if (rec.getNextRunAt() == null || request.getIntervalMinutes() != null) {
                rec.setNextRunAt(Long.valueOf(now + rec.getIntervalMinutes() * 60_000L));
            }
        } else {
            rec.setNextRunAt(null);
        }

        stateStore.saveTaskSchedule(rec);
        return rec;
    }

    public boolean deleteSchedule(String scheduleId) {
        return stateStore.deleteTaskSchedule(scheduleId);
    }

    /**
     * Triggers a periodic patrol schedule immediately, generating either a fresh single task,
     * a polygon task batch, or a polyline task batch, updating schedule counters, and emitting
     * {@code SCHEDULE_TRIGGERED}.
     *
     * @param scheduleId schedule identifier
     * @return generated group and child task views
     */
    public V15Models.DecomposeTaskResponse triggerSchedule(String scheduleId) {
        V15Models.TaskScheduleRecord schedule = stateStore.findTaskSchedule(scheduleId)
                .orElseThrow(() -> new NoSuchElementException("Task schedule not found: " + scheduleId));

        int nextRun = schedule.getRunCount() + 1;
        long now = System.currentTimeMillis();
        V15Models.DecomposeTaskResponse result;

        if (schedule.getPolygonRequest() != null) {
            V15Models.PolygonDecomposeRequest cloned = cloneJson(
                    schedule.getPolygonRequest(), V15Models.PolygonDecomposeRequest.class
            );
            String base = (cloned.getTitle() == null || cloned.getTitle().trim().isEmpty())
                    ? schedule.getName()
                    : cloned.getTitle().trim();
            cloned.setTitle(base + " (Run #" + nextRun + ")");
            result = decomposePolygon(cloned);
        } else if (schedule.getPolylineRequest() != null) {
            V15Models.PolylineDecomposeRequest cloned = cloneJson(
                    schedule.getPolylineRequest(), V15Models.PolylineDecomposeRequest.class
            );
            String base = (cloned.getTitle() == null || cloned.getTitle().trim().isEmpty())
                    ? schedule.getName()
                    : cloned.getTitle().trim();
            cloned.setTitle(base + " (Run #" + nextRun + ")");
            result = decomposePolyline(cloned);
        } else if (schedule.getTaskTemplate() != null) {
            CreateTaskRequest taskReq = cloneJson(schedule.getTaskTemplate(), CreateTaskRequest.class);
            String groupId = generateId("GRP");
            String baseTitle = (taskReq.getTitle() == null || taskReq.getTitle().trim().isEmpty())
                    ? schedule.getName()
                    : taskReq.getTitle().trim();
            taskReq.setTitle(baseTitle + " (Run #" + nextRun + ")");
            taskReq.setParentTaskId(groupId);
            taskReq.setGroupId(groupId);
            taskReq.setGroupType("SCHEDULED");
            LiveTaskView created = liveCrowdService.createTask(taskReq);

            V15Models.TaskGroupRecord group = new V15Models.TaskGroupRecord();
            group.setGroupId(groupId);
            group.setCampaignId(liveCrowdService.getActiveCampaignId());
            group.setName(schedule.getName() + " #" + nextRun);
            group.setDescription(schedule.getDescription());
            group.setGroupType("SCHEDULED");
            group.setChildTaskIds(Collections.singletonList(created.getId()));
            group.setTotalTasks(1);
            group.setCompletedTasks(0);
            group.setCoverageRate(0.0);
            group.setCreatedAt(now);
            stateStore.saveTaskGroup(group);
            emitGroupCreatedEvent(group);

            result = new V15Models.DecomposeTaskResponse(group, Collections.singletonList(created));
        } else {
            throw new IllegalStateException("Schedule " + scheduleId + " has no task template or geometry payload");
        }

        schedule.setRunCount(nextRun);
        schedule.setLastTriggeredAt(Long.valueOf(now));
        schedule.setNextRunAt(schedule.isEnabled()
                ? Long.valueOf(now + Math.max(1, schedule.getIntervalMinutes()) * 60_000L)
                : null);
        stateStore.saveTaskSchedule(schedule);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("scheduleId", schedule.getScheduleId());
        data.put("name", schedule.getName());
        data.put("runCount", Integer.valueOf(nextRun));
        data.put("groupId", result.getGroup() != null ? result.getGroup().getGroupId() : null);
        data.put("createdCount", Integer.valueOf(result.getCreatedTasks().size()));
        data.put("nextRunAt", schedule.getNextRunAt());
        liveCrowdService.publishServerEvent(
                "SCHEDULE_TRIGGERED",
                "Triggered schedule " + schedule.getName() + " (run #" + nextRun + ", "
                        + result.getCreatedTasks().size() + " task(s))",
                data
        );

        return result;
    }

    /**
     * Background periodic runner checking enabled schedules whose {@code nextRunAt <= now}.
     */
    @Scheduled(fixedDelay = 60_000L, initialDelay = 60_000L)
    public void executeDueSchedules() {
        long now = System.currentTimeMillis();
        List<V15Models.TaskScheduleRecord> schedules = stateStore.listTaskSchedules(null);
        for (V15Models.TaskScheduleRecord s : schedules) {
            if (!s.isEnabled() || s.getNextRunAt() == null) {
                continue;
            }
            if (s.getNextRunAt().longValue() <= now) {
                try {
                    triggerSchedule(s.getScheduleId());
                } catch (RuntimeException ex) {
                    LOGGER.warn("Scheduled patrol trigger failed for {}: {}", s.getScheduleId(), ex.getMessage());
                }
            }
        }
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

    private V15Models.TaskGroupRecord refreshGroupCoverage(
            V15Models.TaskGroupRecord source,
            Map<String, LiveTaskView> liveById) {
        V15Models.TaskGroupRecord copy = new V15Models.TaskGroupRecord(source);
        List<String> childIds = copy.getChildTaskIds();
        int total = childIds.size();
        int completed = 0;

        Map<String, LiveTaskView> lookup = liveById;
        boolean anyMissing = false;
        for (String id : childIds) {
            if (!lookup.containsKey(id)) {
                anyMissing = true;
                break;
            }
        }
        if (anyMissing && copy.getCampaignId() != null) {
            Optional<CampaignDetail> archived = stateStore.findCampaign(copy.getCampaignId());
            if (archived.isPresent() && archived.get().getSnapshot() != null
                    && archived.get().getSnapshot().getTasks() != null) {
                Map<String, LiveTaskView> merged = new LinkedHashMap<>(liveById);
                for (LiveTaskView t : archived.get().getSnapshot().getTasks()) {
                    if (t != null && t.getId() != null && !merged.containsKey(t.getId())) {
                        merged.put(t.getId(), t);
                    }
                }
                lookup = merged;
            }
        }

        for (String childId : childIds) {
            LiveTaskView child = lookup.get(childId);
            if (child != null && "COMPLETED".equalsIgnoreCase(child.getStatus())) {
                completed++;
            }
        }
        copy.setTotalTasks(total);
        copy.setCompletedTasks(completed);
        copy.setCoverageRate(total > 0 ? LiveCrowdServiceImpl.round4((double) completed / total) : 0.0);
        return copy;
    }

    private void emitGroupCreatedEvent(V15Models.TaskGroupRecord group) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("groupId", group.getGroupId());
        data.put("name", group.getName());
        data.put("groupType", group.getGroupType());
        data.put("totalTasks", Integer.valueOf(group.getTotalTasks()));
        data.put("childTaskIds", group.getChildTaskIds());
        liveCrowdService.publishServerEvent(
                "TASK_GROUP_CREATED",
                "Created " + group.getGroupType() + " group " + group.getName()
                        + " (" + group.getTotalTasks() + " child tasks)",
                data
        );
    }

    private static List<V15Models.GeoPointDto> sanitizePolygonVertices(List<V15Models.GeoPointDto> raw) {
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        List<V15Models.GeoPointDto> cleaned = new ArrayList<>(raw.size());
        for (V15Models.GeoPointDto pt : raw) {
            if (pt == null || !GeoUtils.isValidLatLng(Double.valueOf(pt.getLat()), Double.valueOf(pt.getLng()))) {
                throw new IllegalArgumentException("All polygon vertices must contain finite WGS84 lat/lng coordinates");
            }
            if (!cleaned.isEmpty()) {
                V15Models.GeoPointDto prev = cleaned.get(cleaned.size() - 1);
                if (Math.abs(prev.getLat() - pt.getLat()) < 1e-9 && Math.abs(prev.getLng() - pt.getLng()) < 1e-9) {
                    continue;
                }
            }
            cleaned.add(new V15Models.GeoPointDto(pt.getLat(), pt.getLng()));
        }
        if (cleaned.size() >= 2) {
            V15Models.GeoPointDto first = cleaned.get(0);
            V15Models.GeoPointDto last = cleaned.get(cleaned.size() - 1);
            if (Math.abs(first.getLat() - last.getLat()) < 1e-9 && Math.abs(first.getLng() - last.getLng()) < 1e-9) {
                cleaned.remove(cleaned.size() - 1);
            }
        }
        return cleaned;
    }

    private static List<V15Models.GeoPointDto> validateWaypoints(List<V15Models.GeoPointDto> raw) {
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        List<V15Models.GeoPointDto> cleaned = new ArrayList<>(raw.size());
        for (V15Models.GeoPointDto pt : raw) {
            if (pt == null || !GeoUtils.isValidLatLng(Double.valueOf(pt.getLat()), Double.valueOf(pt.getLng()))) {
                throw new IllegalArgumentException("All polyline waypoints must contain finite WGS84 lat/lng coordinates");
            }
            cleaned.add(new V15Models.GeoPointDto(pt.getLat(), pt.getLng()));
        }
        return cleaned;
    }

    private static CellTarget extractCellTarget(List<Coordinate> subVerts) {
        double minLng = Double.MAX_VALUE;
        double maxLng = -Double.MAX_VALUE;
        double minLat = Double.MAX_VALUE;
        double maxLat = -Double.MAX_VALUE;
        for (Coordinate c : subVerts) {
            if (c.getLongitude() < minLng) minLng = c.getLongitude();
            if (c.getLongitude() > maxLng) maxLng = c.getLongitude();
            if (c.getLatitude() < minLat) minLat = c.getLatitude();
            if (c.getLatitude() > maxLat) maxLat = c.getLatitude();
        }
        double centerLat = (minLat + maxLat) * 0.5;
        double centerLng = (minLng + maxLng) * 0.5;
        double halfDiag = GeoUtils.haversineMeters(minLat, minLng, maxLat, maxLng) * 0.5;
        return new CellTarget(centerLat, centerLng, halfDiag);
    }

    private static double[] interpolateAlongPolyline(
            List<V15Models.GeoPointDto> waypoints,
            double[] cumulative,
            double targetDist) {
        double total = cumulative[cumulative.length - 1];
        if (targetDist <= 0.0) {
            return new double[]{waypoints.get(0).getLat(), waypoints.get(0).getLng()};
        }
        if (targetDist >= total) {
            V15Models.GeoPointDto last = waypoints.get(waypoints.size() - 1);
            return new double[]{last.getLat(), last.getLng()};
        }
        for (int i = 1; i < cumulative.length; i++) {
            if (targetDist <= cumulative[i] + 1e-9) {
                double legLen = cumulative[i] - cumulative[i - 1];
                double ratio = legLen > 1e-9 ? Math.max(0.0, Math.min(1.0, (targetDist - cumulative[i - 1]) / legLen)) : 0.0;
                V15Models.GeoPointDto a = waypoints.get(i - 1);
                V15Models.GeoPointDto b = waypoints.get(i);
                double lat = a.getLat() + (b.getLat() - a.getLat()) * ratio;
                double lng = a.getLng() + (b.getLng() - a.getLng()) * ratio;
                return new double[]{lat, lng};
            }
        }
        V15Models.GeoPointDto last = waypoints.get(waypoints.size() - 1);
        return new double[]{last.getLat(), last.getLng()};
    }

    private <T> T cloneJson(T source, Class<T> clazz) {
        try {
            return objectMapper.readValue(objectMapper.writeValueAsBytes(source), clazz);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to clone schedule payload: " + ex.getMessage(), ex);
        }
    }

    private String toJsonSafe(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (IOException ex) {
            return "{}";
        }
    }

    private static String generateId(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static final class CellTarget {
        final double lat;
        final double lng;
        final double suggestedRadiusMeters;

        CellTarget(double lat, double lng, double suggestedRadiusMeters) {
            this.lat = lat;
            this.lng = lng;
            this.suggestedRadiusMeters = suggestedRadiusMeters;
        }
    }
}
