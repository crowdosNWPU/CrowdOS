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
package cn.crowdos.server.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared DTO collection for CrowdOS v1.5.0 IEEE TMC Paper OS capabilities:
 * <ul>
 *   <li>TRAF spatial polygon/polyline decomposition &amp; periodic patrol task schedules;</li>
 *   <li>IRM cross-task data reuse &amp; opportunistic task bundling;</li>
 *   <li>Kernel {@code InterruptManager} SLA watchdog &amp; automatic reassignment;</li>
 *   <li>TRO IDW spatial heatmap interpolation.</li>
 * </ul>
 */
public final class V15Models {

    private V15Models() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class GeoPointDto {
        private double lat;
        private double lng;

        public GeoPointDto() {
        }

        public GeoPointDto(double lat, double lng) {
            this.lat = lat;
            this.lng = lng;
        }

        public double getLat() {
            return lat;
        }

        public void setLat(double lat) {
            this.lat = lat;
        }

        public double getLng() {
            return lng;
        }

        public void setLng(double lng) {
            this.lng = lng;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PolygonDecomposeRequest {
        private String title;
        private String description;
        private List<GeoPointDto> vertices = new ArrayList<>();
        private Integer gridCols;
        private Integer gridRows;
        private Double geofenceMeters;
        private Double rewardPerTask;
        private Integer minSubmissions;
        private String verificationMode;
        private String formTemplateId;
        private List<String> requiredSkills = new ArrayList<>();
        private Integer slaMinutes;
        private Boolean openForClaim;
        private Boolean requireWatermark;

        public PolygonDecomposeRequest() {
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public List<GeoPointDto> getVertices() {
            return vertices;
        }

        public void setVertices(List<GeoPointDto> vertices) {
            this.vertices = vertices == null ? new ArrayList<>() : new ArrayList<>(vertices);
        }

        public Integer getGridCols() {
            return gridCols;
        }

        public void setGridCols(Integer gridCols) {
            this.gridCols = gridCols;
        }

        public Integer getGridRows() {
            return gridRows;
        }

        public void setGridRows(Integer gridRows) {
            this.gridRows = gridRows;
        }

        public Double getGeofenceMeters() {
            return geofenceMeters;
        }

        public void setGeofenceMeters(Double geofenceMeters) {
            this.geofenceMeters = geofenceMeters;
        }

        public Double getRewardPerTask() {
            return rewardPerTask;
        }

        public void setRewardPerTask(Double rewardPerTask) {
            this.rewardPerTask = rewardPerTask;
        }

        public Integer getMinSubmissions() {
            return minSubmissions;
        }

        public void setMinSubmissions(Integer minSubmissions) {
            this.minSubmissions = minSubmissions;
        }

        public String getVerificationMode() {
            return verificationMode;
        }

        public void setVerificationMode(String verificationMode) {
            this.verificationMode = verificationMode;
        }

        public String getFormTemplateId() {
            return formTemplateId;
        }

        public void setFormTemplateId(String formTemplateId) {
            this.formTemplateId = formTemplateId;
        }

        public List<String> getRequiredSkills() {
            return requiredSkills;
        }

        public void setRequiredSkills(List<String> requiredSkills) {
            this.requiredSkills = requiredSkills == null ? new ArrayList<>() : new ArrayList<>(requiredSkills);
        }

        public Integer getSlaMinutes() {
            return slaMinutes;
        }

        public void setSlaMinutes(Integer slaMinutes) {
            this.slaMinutes = slaMinutes;
        }

        public Boolean getOpenForClaim() {
            return openForClaim;
        }

        public void setOpenForClaim(Boolean openForClaim) {
            this.openForClaim = openForClaim;
        }

        public Boolean getRequireWatermark() {
            return requireWatermark;
        }

        public void setRequireWatermark(Boolean requireWatermark) {
            this.requireWatermark = requireWatermark;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PolylineDecomposeRequest {
        private String title;
        private String description;
        private List<GeoPointDto> waypoints = new ArrayList<>();
        private Double segmentLengthMeters;
        private Integer maxSegments;
        private Double geofenceMeters;
        private Double rewardPerTask;
        private Integer minSubmissions;
        private String verificationMode;
        private String formTemplateId;
        private List<String> requiredSkills = new ArrayList<>();
        private Integer slaMinutes;
        private Boolean openForClaim;
        private Boolean requireWatermark;

        public PolylineDecomposeRequest() {
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public List<GeoPointDto> getWaypoints() {
            return waypoints;
        }

        public void setWaypoints(List<GeoPointDto> waypoints) {
            this.waypoints = waypoints == null ? new ArrayList<>() : new ArrayList<>(waypoints);
        }

        public Double getSegmentLengthMeters() {
            return segmentLengthMeters;
        }

        public void setSegmentLengthMeters(Double segmentLengthMeters) {
            this.segmentLengthMeters = segmentLengthMeters;
        }

        public Integer getMaxSegments() {
            return maxSegments;
        }

        public void setMaxSegments(Integer maxSegments) {
            this.maxSegments = maxSegments;
        }

        public Double getGeofenceMeters() {
            return geofenceMeters;
        }

        public void setGeofenceMeters(Double geofenceMeters) {
            this.geofenceMeters = geofenceMeters;
        }

        public Double getRewardPerTask() {
            return rewardPerTask;
        }

        public void setRewardPerTask(Double rewardPerTask) {
            this.rewardPerTask = rewardPerTask;
        }

        public Integer getMinSubmissions() {
            return minSubmissions;
        }

        public void setMinSubmissions(Integer minSubmissions) {
            this.minSubmissions = minSubmissions;
        }

        public String getVerificationMode() {
            return verificationMode;
        }

        public void setVerificationMode(String verificationMode) {
            this.verificationMode = verificationMode;
        }

        public String getFormTemplateId() {
            return formTemplateId;
        }

        public void setFormTemplateId(String formTemplateId) {
            this.formTemplateId = formTemplateId;
        }

        public List<String> getRequiredSkills() {
            return requiredSkills;
        }

        public void setRequiredSkills(List<String> requiredSkills) {
            this.requiredSkills = requiredSkills == null ? new ArrayList<>() : new ArrayList<>(requiredSkills);
        }

        public Integer getSlaMinutes() {
            return slaMinutes;
        }

        public void setSlaMinutes(Integer slaMinutes) {
            this.slaMinutes = slaMinutes;
        }

        public Boolean getOpenForClaim() {
            return openForClaim;
        }

        public void setOpenForClaim(Boolean openForClaim) {
            this.openForClaim = openForClaim;
        }

        public Boolean getRequireWatermark() {
            return requireWatermark;
        }

        public void setRequireWatermark(Boolean requireWatermark) {
            this.requireWatermark = requireWatermark;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class TaskGroupRecord {
        private String groupId;
        private String campaignId;
        private String name;
        private String description;
        private String groupType = "SINGLE";
        private String geometryJson;
        private List<String> childTaskIds = new ArrayList<>();
        private int totalTasks;
        private int completedTasks;
        private double coverageRate;
        private long createdAt;

        public TaskGroupRecord() {
        }

        public TaskGroupRecord(TaskGroupRecord other) {
            if (other != null) {
                this.groupId = other.groupId;
                this.campaignId = other.campaignId;
                this.name = other.name;
                this.description = other.description;
                this.groupType = other.groupType;
                this.geometryJson = other.geometryJson;
                this.childTaskIds = other.childTaskIds == null
                        ? new ArrayList<>()
                        : new ArrayList<>(other.childTaskIds);
                this.totalTasks = other.totalTasks;
                this.completedTasks = other.completedTasks;
                this.coverageRate = other.coverageRate;
                this.createdAt = other.createdAt;
            }
        }

        public String getGroupId() {
            return groupId;
        }

        public void setGroupId(String groupId) {
            this.groupId = groupId;
        }

        public String getCampaignId() {
            return campaignId;
        }

        public void setCampaignId(String campaignId) {
            this.campaignId = campaignId;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public String getGroupType() {
            return groupType;
        }

        public void setGroupType(String groupType) {
            this.groupType = (groupType == null || groupType.trim().isEmpty()) ? "SINGLE" : groupType.trim();
        }

        public String getGeometryJson() {
            return geometryJson;
        }

        public void setGeometryJson(String geometryJson) {
            this.geometryJson = geometryJson;
        }

        public List<String> getChildTaskIds() {
            return childTaskIds;
        }

        public void setChildTaskIds(List<String> childTaskIds) {
            this.childTaskIds = childTaskIds == null ? new ArrayList<>() : new ArrayList<>(childTaskIds);
        }

        public int getTotalTasks() {
            return totalTasks;
        }

        public void setTotalTasks(int totalTasks) {
            this.totalTasks = Math.max(0, totalTasks);
        }

        public int getCompletedTasks() {
            return completedTasks;
        }

        public void setCompletedTasks(int completedTasks) {
            this.completedTasks = Math.max(0, completedTasks);
        }

        public double getCoverageRate() {
            return coverageRate;
        }

        public void setCoverageRate(double coverageRate) {
            this.coverageRate = coverageRate;
        }

        public long getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(long createdAt) {
            this.createdAt = createdAt;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DecomposeTaskResponse {
        private TaskGroupRecord group;
        private List<LiveTaskView> createdTasks = new ArrayList<>();

        public DecomposeTaskResponse() {
        }

        public DecomposeTaskResponse(TaskGroupRecord group, List<LiveTaskView> createdTasks) {
            this.group = group;
            this.createdTasks = createdTasks == null ? new ArrayList<>() : new ArrayList<>(createdTasks);
        }

        public TaskGroupRecord getGroup() {
            return group;
        }

        public void setGroup(TaskGroupRecord group) {
            this.group = group;
        }

        public List<LiveTaskView> getCreatedTasks() {
            return createdTasks;
        }

        public void setCreatedTasks(List<LiveTaskView> createdTasks) {
            this.createdTasks = createdTasks == null ? new ArrayList<>() : new ArrayList<>(createdTasks);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class TaskScheduleRecord {
        private String scheduleId;
        private String campaignId;
        private String name;
        private String description;
        private int intervalMinutes;
        private boolean enabled = true;
        private CreateTaskRequest taskTemplate;
        private PolygonDecomposeRequest polygonRequest;
        private PolylineDecomposeRequest polylineRequest;
        private Long lastTriggeredAt;
        private Long nextRunAt;
        private int runCount;
        private long createdAt;

        public TaskScheduleRecord() {
        }

        public TaskScheduleRecord(TaskScheduleRecord other) {
            if (other != null) {
                this.scheduleId = other.scheduleId;
                this.campaignId = other.campaignId;
                this.name = other.name;
                this.description = other.description;
                this.intervalMinutes = other.intervalMinutes;
                this.enabled = other.enabled;
                this.taskTemplate = other.taskTemplate;
                this.polygonRequest = other.polygonRequest;
                this.polylineRequest = other.polylineRequest;
                this.lastTriggeredAt = other.lastTriggeredAt;
                this.nextRunAt = other.nextRunAt;
                this.runCount = other.runCount;
                this.createdAt = other.createdAt;
            }
        }

        public String getScheduleId() {
            return scheduleId;
        }

        public void setScheduleId(String scheduleId) {
            this.scheduleId = scheduleId;
        }

        public String getCampaignId() {
            return campaignId;
        }

        public void setCampaignId(String campaignId) {
            this.campaignId = campaignId;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public int getIntervalMinutes() {
            return intervalMinutes;
        }

        public void setIntervalMinutes(int intervalMinutes) {
            this.intervalMinutes = intervalMinutes;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public CreateTaskRequest getTaskTemplate() {
            return taskTemplate;
        }

        public void setTaskTemplate(CreateTaskRequest taskTemplate) {
            this.taskTemplate = taskTemplate;
        }

        public PolygonDecomposeRequest getPolygonRequest() {
            return polygonRequest;
        }

        public void setPolygonRequest(PolygonDecomposeRequest polygonRequest) {
            this.polygonRequest = polygonRequest;
        }

        public PolylineDecomposeRequest getPolylineRequest() {
            return polylineRequest;
        }

        public void setPolylineRequest(PolylineDecomposeRequest polylineRequest) {
            this.polylineRequest = polylineRequest;
        }

        public Long getLastTriggeredAt() {
            return lastTriggeredAt;
        }

        public void setLastTriggeredAt(Long lastTriggeredAt) {
            this.lastTriggeredAt = lastTriggeredAt;
        }

        public Long getNextRunAt() {
            return nextRunAt;
        }

        public void setNextRunAt(Long nextRunAt) {
            this.nextRunAt = nextRunAt;
        }

        public int getRunCount() {
            return runCount;
        }

        public void setRunCount(int runCount) {
            this.runCount = Math.max(0, runCount);
        }

        public long getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(long createdAt) {
            this.createdAt = createdAt;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CreateScheduleRequest {
        private String name;
        private String description;
        private Integer intervalMinutes;
        private Boolean enabled;
        private CreateTaskRequest taskTemplate;
        private PolygonDecomposeRequest polygonRequest;
        private PolylineDecomposeRequest polylineRequest;

        public CreateScheduleRequest() {
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public Integer getIntervalMinutes() {
            return intervalMinutes;
        }

        public void setIntervalMinutes(Integer intervalMinutes) {
            this.intervalMinutes = intervalMinutes;
        }

        public Boolean getEnabled() {
            return enabled;
        }

        public void setEnabled(Boolean enabled) {
            this.enabled = enabled;
        }

        public CreateTaskRequest getTaskTemplate() {
            return taskTemplate;
        }

        public void setTaskTemplate(CreateTaskRequest taskTemplate) {
            this.taskTemplate = taskTemplate;
        }

        public PolygonDecomposeRequest getPolygonRequest() {
            return polygonRequest;
        }

        public void setPolygonRequest(PolygonDecomposeRequest polygonRequest) {
            this.polygonRequest = polygonRequest;
        }

        public PolylineDecomposeRequest getPolylineRequest() {
            return polylineRequest;
        }

        public void setPolylineRequest(PolylineDecomposeRequest polylineRequest) {
            this.polylineRequest = polylineRequest;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ReusableDataCandidate {
        private String sourceTaskId;
        private String sourceTaskTitle;
        private String sourceSubmissionId;
        private String participantId;
        private double distanceMeters;
        private double ageMinutes;
        private String reviewStatus;
        private Double numericValue;
        private String categoryValue;
        private String payload;
        private String mediaId;
        private Map<String, Object> formAnswers;
        private Map<String, Object> sensorReadings;
        private Double aiReviewScore;

        public ReusableDataCandidate() {
        }

        public String getSourceTaskId() {
            return sourceTaskId;
        }

        public void setSourceTaskId(String sourceTaskId) {
            this.sourceTaskId = sourceTaskId;
        }

        public String getSourceTaskTitle() {
            return sourceTaskTitle;
        }

        public void setSourceTaskTitle(String sourceTaskTitle) {
            this.sourceTaskTitle = sourceTaskTitle;
        }

        public String getSourceSubmissionId() {
            return sourceSubmissionId;
        }

        public void setSourceSubmissionId(String sourceSubmissionId) {
            this.sourceSubmissionId = sourceSubmissionId;
        }

        public String getParticipantId() {
            return participantId;
        }

        public void setParticipantId(String participantId) {
            this.participantId = participantId;
        }

        public double getDistanceMeters() {
            return distanceMeters;
        }

        public void setDistanceMeters(double distanceMeters) {
            this.distanceMeters = distanceMeters;
        }

        public double getAgeMinutes() {
            return ageMinutes;
        }

        public void setAgeMinutes(double ageMinutes) {
            this.ageMinutes = ageMinutes;
        }

        public String getReviewStatus() {
            return reviewStatus;
        }

        public void setReviewStatus(String reviewStatus) {
            this.reviewStatus = reviewStatus;
        }

        public Double getNumericValue() {
            return numericValue;
        }

        public void setNumericValue(Double numericValue) {
            this.numericValue = numericValue;
        }

        public String getCategoryValue() {
            return categoryValue;
        }

        public void setCategoryValue(String categoryValue) {
            this.categoryValue = categoryValue;
        }

        public String getPayload() {
            return payload;
        }

        public void setPayload(String payload) {
            this.payload = payload;
        }

        public String getMediaId() {
            return mediaId;
        }

        public void setMediaId(String mediaId) {
            this.mediaId = mediaId;
        }

        public Map<String, Object> getFormAnswers() {
            return formAnswers;
        }

        public void setFormAnswers(Map<String, Object> formAnswers) {
            this.formAnswers = formAnswers == null ? null : new LinkedHashMap<>(formAnswers);
        }

        public Map<String, Object> getSensorReadings() {
            return sensorReadings;
        }

        public void setSensorReadings(Map<String, Object> sensorReadings) {
            this.sensorReadings = sensorReadings == null ? null : new LinkedHashMap<>(sensorReadings);
        }

        public Double getAiReviewScore() {
            return aiReviewScore;
        }

        public void setAiReviewScore(Double aiReviewScore) {
            this.aiReviewScore = aiReviewScore;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ReuseDataRequest {
        private String sourceTaskId;
        private String sourceSubmissionId;
        private String note;

        public ReuseDataRequest() {
        }

        public String getSourceTaskId() {
            return sourceTaskId;
        }

        public void setSourceTaskId(String sourceTaskId) {
            this.sourceTaskId = sourceTaskId;
        }

        public String getSourceSubmissionId() {
            return sourceSubmissionId;
        }

        public void setSourceSubmissionId(String sourceSubmissionId) {
            this.sourceSubmissionId = sourceSubmissionId;
        }

        public String getNote() {
            return note;
        }

        public void setNote(String note) {
            this.note = note;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BundleStopView {
        private int order;
        private String taskId;
        private String title;
        private Double latitude;
        private Double longitude;
        private double rewardPool;
        private double distanceFromPrevMeters;
        private String status;

        public BundleStopView() {
        }

        public BundleStopView(BundleStopView other) {
            if (other != null) {
                this.order = other.order;
                this.taskId = other.taskId;
                this.title = other.title;
                this.latitude = other.latitude;
                this.longitude = other.longitude;
                this.rewardPool = other.rewardPool;
                this.distanceFromPrevMeters = other.distanceFromPrevMeters;
                this.status = other.status;
            }
        }

        public int getOrder() {
            return order;
        }

        public void setOrder(int order) {
            this.order = order;
        }

        public String getTaskId() {
            return taskId;
        }

        public void setTaskId(String taskId) {
            this.taskId = taskId;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public Double getLatitude() {
            return latitude;
        }

        public void setLatitude(Double latitude) {
            this.latitude = latitude;
        }

        public Double getLongitude() {
            return longitude;
        }

        public void setLongitude(Double longitude) {
            this.longitude = longitude;
        }

        public double getRewardPool() {
            return rewardPool;
        }

        public void setRewardPool(double rewardPool) {
            this.rewardPool = rewardPool;
        }

        public double getDistanceFromPrevMeters() {
            return distanceFromPrevMeters;
        }

        public void setDistanceFromPrevMeters(double distanceFromPrevMeters) {
            this.distanceFromPrevMeters = distanceFromPrevMeters;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class TaskBundleRecord {
        private String bundleId;
        private String campaignId;
        private String name;
        private List<String> taskIds = new ArrayList<>();
        private List<BundleStopView> orderedStops = new ArrayList<>();
        private double totalReward;
        private double estimatedRouteMeters;
        private String status = "OPEN";
        private String claimedByParticipantId;
        private long createdAt;
        private Long claimedAt;

        public TaskBundleRecord() {
        }

        public TaskBundleRecord(TaskBundleRecord other) {
            if (other != null) {
                this.bundleId = other.bundleId;
                this.campaignId = other.campaignId;
                this.name = other.name;
                this.taskIds = other.taskIds == null ? new ArrayList<>() : new ArrayList<>(other.taskIds);
                this.orderedStops = new ArrayList<>();
                if (other.orderedStops != null) {
                    for (BundleStopView stop : other.orderedStops) {
                        this.orderedStops.add(stop == null ? null : new BundleStopView(stop));
                    }
                }
                this.totalReward = other.totalReward;
                this.estimatedRouteMeters = other.estimatedRouteMeters;
                this.status = other.status;
                this.claimedByParticipantId = other.claimedByParticipantId;
                this.createdAt = other.createdAt;
                this.claimedAt = other.claimedAt;
            }
        }

        public String getBundleId() {
            return bundleId;
        }

        public void setBundleId(String bundleId) {
            this.bundleId = bundleId;
        }

        public String getCampaignId() {
            return campaignId;
        }

        public void setCampaignId(String campaignId) {
            this.campaignId = campaignId;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public List<String> getTaskIds() {
            return taskIds;
        }

        public void setTaskIds(List<String> taskIds) {
            this.taskIds = taskIds == null ? new ArrayList<>() : new ArrayList<>(taskIds);
        }

        public List<BundleStopView> getOrderedStops() {
            return orderedStops;
        }

        public void setOrderedStops(List<BundleStopView> orderedStops) {
            this.orderedStops = orderedStops == null ? new ArrayList<>() : new ArrayList<>(orderedStops);
        }

        public double getTotalReward() {
            return totalReward;
        }

        public void setTotalReward(double totalReward) {
            this.totalReward = totalReward;
        }

        public double getEstimatedRouteMeters() {
            return estimatedRouteMeters;
        }

        public void setEstimatedRouteMeters(double estimatedRouteMeters) {
            this.estimatedRouteMeters = estimatedRouteMeters;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = (status == null || status.trim().isEmpty()) ? "OPEN" : status.trim();
        }

        public String getClaimedByParticipantId() {
            return claimedByParticipantId;
        }

        public void setClaimedByParticipantId(String claimedByParticipantId) {
            this.claimedByParticipantId = claimedByParticipantId;
        }

        public long getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(long createdAt) {
            this.createdAt = createdAt;
        }

        public Long getClaimedAt() {
            return claimedAt;
        }

        public void setClaimedAt(Long claimedAt) {
            this.claimedAt = claimedAt;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AutoBundleRequest {
        private Integer maxBundleSize;
        private Double maxDistanceMeters;
        private String namePrefix;

        public AutoBundleRequest() {
        }

        public Integer getMaxBundleSize() {
            return maxBundleSize;
        }

        public void setMaxBundleSize(Integer maxBundleSize) {
            this.maxBundleSize = maxBundleSize;
        }

        public Double getMaxDistanceMeters() {
            return maxDistanceMeters;
        }

        public void setMaxDistanceMeters(Double maxDistanceMeters) {
            this.maxDistanceMeters = maxDistanceMeters;
        }

        public String getNamePrefix() {
            return namePrefix;
        }

        public void setNamePrefix(String namePrefix) {
            this.namePrefix = namePrefix;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ClaimBundleRequest {
        private String participantId;

        public ClaimBundleRequest() {
        }

        public ClaimBundleRequest(String participantId) {
            this.participantId = participantId;
        }

        public String getParticipantId() {
            return participantId;
        }

        public void setParticipantId(String participantId) {
            this.participantId = participantId;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class InterruptTaskRequest {
        private String reason;
        private Boolean requeue;
        private Boolean autoRedispatch;
        private String excludeParticipantId;

        public InterruptTaskRequest() {
        }

        public String getReason() {
            return reason;
        }

        public void setReason(String reason) {
            this.reason = reason;
        }

        public Boolean getRequeue() {
            return requeue;
        }

        public void setRequeue(Boolean requeue) {
            this.requeue = requeue;
        }

        public Boolean getAutoRedispatch() {
            return autoRedispatch;
        }

        public void setAutoRedispatch(Boolean autoRedispatch) {
            this.autoRedispatch = autoRedispatch;
        }

        public String getExcludeParticipantId() {
            return excludeParticipantId;
        }

        public void setExcludeParticipantId(String excludeParticipantId) {
            this.excludeParticipantId = excludeParticipantId;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class InterruptTaskResponse {
        private String taskId;
        private boolean interrupted;
        private boolean requeued;
        private boolean redispatched;
        private int reassignCount;
        private List<String> previousAssignees = new ArrayList<>();
        private List<String> newAssignees = new ArrayList<>();
        private String reason;

        public InterruptTaskResponse() {
        }

        public String getTaskId() {
            return taskId;
        }

        public void setTaskId(String taskId) {
            this.taskId = taskId;
        }

        public boolean isInterrupted() {
            return interrupted;
        }

        public void setInterrupted(boolean interrupted) {
            this.interrupted = interrupted;
        }

        public boolean isRequeued() {
            return requeued;
        }

        public void setRequeued(boolean requeued) {
            this.requeued = requeued;
        }

        public boolean isRedispatched() {
            return redispatched;
        }

        public void setRedispatched(boolean redispatched) {
            this.redispatched = redispatched;
        }

        public int getReassignCount() {
            return reassignCount;
        }

        public void setReassignCount(int reassignCount) {
            this.reassignCount = Math.max(0, reassignCount);
        }

        public List<String> getPreviousAssignees() {
            return previousAssignees;
        }

        public void setPreviousAssignees(List<String> previousAssignees) {
            this.previousAssignees = previousAssignees == null
                    ? new ArrayList<>()
                    : new ArrayList<>(previousAssignees);
        }

        public List<String> getNewAssignees() {
            return newAssignees;
        }

        public void setNewAssignees(List<String> newAssignees) {
            this.newAssignees = newAssignees == null ? new ArrayList<>() : new ArrayList<>(newAssignees);
        }

        public String getReason() {
            return reason;
        }

        public void setReason(String reason) {
            this.reason = reason;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SlaSweepResponse {
        private int checkedTasks;
        private int interruptedCount;
        private int redispatchedCount;
        private List<InterruptTaskResponse> events = new ArrayList<>();

        public SlaSweepResponse() {
        }

        public int getCheckedTasks() {
            return checkedTasks;
        }

        public void setCheckedTasks(int checkedTasks) {
            this.checkedTasks = Math.max(0, checkedTasks);
        }

        public int getInterruptedCount() {
            return interruptedCount;
        }

        public void setInterruptedCount(int interruptedCount) {
            this.interruptedCount = Math.max(0, interruptedCount);
        }

        public int getRedispatchedCount() {
            return redispatchedCount;
        }

        public void setRedispatchedCount(int redispatchedCount) {
            this.redispatchedCount = Math.max(0, redispatchedCount);
        }

        public List<InterruptTaskResponse> getEvents() {
            return events;
        }

        public void setEvents(List<InterruptTaskResponse> events) {
            this.events = events == null ? new ArrayList<>() : new ArrayList<>(events);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SpatialHeatmapCell {
        private int row;
        private int col;
        private double lat;
        private double lng;
        private double value;
        private double weightSum;
        private int sampleCount;

        public SpatialHeatmapCell() {
        }

        public int getRow() {
            return row;
        }

        public void setRow(int row) {
            this.row = row;
        }

        public int getCol() {
            return col;
        }

        public void setCol(int col) {
            this.col = col;
        }

        public double getLat() {
            return lat;
        }

        public void setLat(double lat) {
            this.lat = lat;
        }

        public double getLng() {
            return lng;
        }

        public void setLng(double lng) {
            this.lng = lng;
        }

        public double getValue() {
            return value;
        }

        public void setValue(double value) {
            this.value = value;
        }

        public double getWeightSum() {
            return weightSum;
        }

        public void setWeightSum(double weightSum) {
            this.weightSum = weightSum;
        }

        public int getSampleCount() {
            return sampleCount;
        }

        public void setSampleCount(int sampleCount) {
            this.sampleCount = Math.max(0, sampleCount);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SpatialHeatmapResponse {
        private String metric;
        private int sampleCount;
        private int gridSize;
        private double minLat;
        private double maxLat;
        private double minLng;
        private double maxLng;
        private double minValue;
        private double maxValue;
        private double meanValue;
        private double power;
        private List<SpatialHeatmapCell> cells = new ArrayList<>();
        private List<Map<String, Object>> samples = new ArrayList<>();

        public SpatialHeatmapResponse() {
        }

        public String getMetric() {
            return metric;
        }

        public void setMetric(String metric) {
            this.metric = metric;
        }

        public int getSampleCount() {
            return sampleCount;
        }

        public void setSampleCount(int sampleCount) {
            this.sampleCount = Math.max(0, sampleCount);
        }

        public int getGridSize() {
            return gridSize;
        }

        public void setGridSize(int gridSize) {
            this.gridSize = Math.max(0, gridSize);
        }

        public double getMinLat() {
            return minLat;
        }

        public void setMinLat(double minLat) {
            this.minLat = minLat;
        }

        public double getMaxLat() {
            return maxLat;
        }

        public void setMaxLat(double maxLat) {
            this.maxLat = maxLat;
        }

        public double getMinLng() {
            return minLng;
        }

        public void setMinLng(double minLng) {
            this.minLng = minLng;
        }

        public double getMaxLng() {
            return maxLng;
        }

        public void setMaxLng(double maxLng) {
            this.maxLng = maxLng;
        }

        public double getMinValue() {
            return minValue;
        }

        public void setMinValue(double minValue) {
            this.minValue = minValue;
        }

        public double getMaxValue() {
            return maxValue;
        }

        public void setMaxValue(double maxValue) {
            this.maxValue = maxValue;
        }

        public double getMeanValue() {
            return meanValue;
        }

        public void setMeanValue(double meanValue) {
            this.meanValue = meanValue;
        }

        public double getPower() {
            return power;
        }

        public void setPower(double power) {
            this.power = power;
        }

        public List<SpatialHeatmapCell> getCells() {
            return cells;
        }

        public void setCells(List<SpatialHeatmapCell> cells) {
            this.cells = cells == null ? new ArrayList<>() : new ArrayList<>(cells);
        }

        public List<Map<String, Object>> getSamples() {
            return samples;
        }

        public void setSamples(List<Map<String, Object>> samples) {
            this.samples = samples == null ? new ArrayList<>() : new ArrayList<>(samples);
        }
    }
}
