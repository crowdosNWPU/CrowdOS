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
package cn.crowdos.server.controller;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Package-private OpenAPI 3.0.3 {@code components} builder extracted from
 * {@link OpenApiSpecBuilder} to keep both specification files cohesive and maintainable.
 */
final class OpenApiComponentsSupport {

    private OpenApiComponentsSupport() {
    }

    static Map<String, Object> buildComponents() {
        Map<String, Object> schemas = new LinkedHashMap<>();
        schemas.put("ErrorResponse", objectWithProps(
                prop("timestamp", "integer"),
                prop("status", "integer"),
                prop("error", "string"),
                prop("code", "string"),
                prop("message", "string")
        ));
        schemas.put("DeleteTaskResponse", objectWithProps(
                prop("taskId", "string"),
                prop("deleted", "boolean"),
                prop("softDeleted", "boolean"),
                prop("deletedAt", "integer"),
                prop("deletedBy", "string"),
                prop("deleteReason", "string")
        ));
        schemas.put("SystemHealthResponse", objectWithProps(
                prop("status", "string"),
                prop("version", "string"),
                prop("activeAlgorithm", "string"),
                prop("registeredAlgorithmCount", "integer"),
                prop("totalTasks", "integer"),
                prop("activeTasks", "integer"),
                prop("completedTasks", "integer"),
                prop("totalParticipants", "integer"),
                prop("onlineParticipants", "integer"),
                prop("humanParticipants", "integer"),
                prop("virtualParticipants", "integer"),
                prop("storageType", "string"),
                prop("storageDir", "string"),
                prop("sseSubscribers", "integer"),
                prop("uptimeMillis", "integer"),
                prop("nodeTypeCounts", "object")
        ));
        schemas.put("SystemSnapshotResponse", objectWithProps(
                propRef("health", "SystemHealthResponse"),
                propArrayRef("tasks", "LiveTaskView"),
                propArrayRef("participants", "LiveParticipantView"),
                propArray("assignments", "object"),
                propArray("leaderboard", "object"),
                propArray("recentEvents", "object")
        ));
        schemas.put("LiveTaskView", objectWithProps(
                prop("id", "string"),
                prop("title", "string"),
                prop("description", "string"),
                prop("x", "number"),
                prop("y", "number"),
                prop("radius", "number"),
                prop("taskType", "string"),
                prop("status", "string"),
                propArray("requiredSkills", "string"),
                prop("minReliability", "number"),
                prop("maxBudget", "number"),
                prop("rewardPool", "number"),
                propArray("dependencyTaskIds", "string"),
                prop("minSubmissions", "integer"),
                propArray("assignedParticipantIds", "string"),
                prop("submissionCount", "integer"),
                prop("qualityReport", "object"),
                prop("rewardAllocations", "object"),
                prop("trueValue", "number"),
                prop("createdAt", "integer"),
                propArray("allowedNodeTypes", "string"),
                prop("minBatteryLevel", "number"),
                prop("minSpeed", "number"),
                prop("minSensingRadius", "number"),
                prop("minPayloadCapacity", "number"),
                prop("requiredRange", "number"),
                prop("requireSecondReview", "boolean"),
                propArray("annotationLabels", "string"),
                prop("creatorUserId", "string"),
                prop("creatorDisplayName", "string"),
                prop("deletedAt", "integer"),
                prop("deletedBy", "string"),
                prop("deleteReason", "string"),
                propArrayRef("mediaAttachments", "MediaItemView")
        ));
        schemas.put("CreateTaskRequest", objectWithProps(
                prop("title", "string"),
                prop("description", "string"),
                prop("x", "number"),
                prop("y", "number"),
                prop("radius", "number"),
                prop("taskType", "string"),
                propArray("requiredSkills", "string"),
                prop("minReliability", "number"),
                prop("maxBudget", "number"),
                prop("rewardPool", "number"),
                propArray("dependencyTaskIds", "string"),
                prop("minSubmissions", "integer"),
                prop("trueValue", "number"),
                propArray("allowedNodeTypes", "string"),
                prop("minBatteryLevel", "number"),
                prop("minSpeed", "number"),
                prop("minSensingRadius", "number"),
                prop("minPayloadCapacity", "number"),
                prop("requiredRange", "number"),
                prop("requireSecondReview", "boolean"),
                propArray("annotationLabels", "string"),
                propArrayRef("mediaAttachments", "MediaItemView")
        ));
        schemas.put("DispatchRequest", objectWithProps(
                propArray("taskIds", "string"),
                prop("algorithm", "string"),
                prop("privacyEpsilon", "number")
        ));
        schemas.put("DispatchResponse", objectWithProps(
                prop("algorithm", "string"),
                prop("dispatchedTaskCount", "integer"),
                prop("totalAssignedWorkers", "integer"),
                prop("totalTravelDistance", "number"),
                prop("totalEstimatedCost", "number"),
                propArray("edges", "object"),
                prop("auctionPayments", "object"),
                prop("meanPerturbationDistance", "number"),
                prop("travelOverheadRatio", "number"),
                propRef("incentiveSummary", "IncentiveMechanismSummary")
        ));
        schemas.put("EvaluateTaskRequest", objectWithProps(
                prop("method", "string")
        ));
        schemas.put("EvaluateTaskResponse", objectWithProps(
                prop("taskId", "string"),
                prop("method", "string"),
                prop("qualityReport", "object"),
                prop("rewardAllocations", "object"),
                prop("leaderboardUpdated", "boolean")
        ));
        schemas.put("SubmitDataRequest", objectWithProps(
                prop("participantId", "string"),
                prop("numericValue", "number"),
                prop("categoryValue", "string"),
                prop("payload", "string"),
                prop("autoEvaluate", "boolean"),
                prop("evaluationMethod", "string"),
                prop("mediaId", "string")
        ));
        schemas.put("SubmissionAckResponse", objectWithProps(
                prop("submission", "object"),
                prop("taskSubmissionCount", "integer"),
                prop("autoEvaluated", "boolean"),
                propRef("evaluation", "EvaluateTaskResponse"),
                propRef("media", "MediaItemView")
        ));
        schemas.put("LiveParticipantView", objectWithProps(
                prop("id", "string"),
                prop("name", "string"),
                prop("x", "number"),
                prop("y", "number"),
                prop("status", "string"),
                prop("kind", "string"),
                propArray("skills", "string"),
                prop("reliability", "number"),
                prop("bidCost", "number"),
                prop("malicious", "boolean"),
                prop("credibility", "integer"),
                prop("trusted", "boolean"),
                prop("totalRewards", "number"),
                propArray("assignedTaskIds", "string"),
                prop("lastActiveAt", "integer"),
                prop("nodeType", "string"),
                prop("batteryLevel", "number"),
                prop("maxRange", "number"),
                prop("speed", "number"),
                prop("sensingRadius", "number"),
                prop("energyPerDistance", "number"),
                prop("payloadCapacity", "number"),
                prop("perturbedX", "number"),
                prop("perturbedY", "number"),
                prop("perturbationDistance", "number")
        ));
        schemas.put("RegisterParticipantRequest", objectWithProps(
                prop("id", "string"),
                prop("name", "string"),
                prop("x", "number"),
                prop("y", "number"),
                propArray("skills", "string"),
                prop("reliability", "number"),
                prop("bidCost", "number"),
                prop("kind", "string"),
                prop("malicious", "boolean"),
                prop("nodeType", "string"),
                prop("batteryLevel", "number"),
                prop("maxRange", "number"),
                prop("speed", "number"),
                prop("sensingRadius", "number"),
                prop("energyPerDistance", "number"),
                prop("payloadCapacity", "number")
        ));
        schemas.put("UpdateParticipantRequest", objectWithProps(
                prop("name", "string"),
                prop("x", "number"),
                prop("y", "number"),
                prop("status", "string"),
                propArray("skills", "string"),
                prop("reliability", "number"),
                prop("bidCost", "number"),
                prop("nodeType", "string"),
                prop("batteryLevel", "number"),
                prop("maxRange", "number"),
                prop("speed", "number"),
                prop("sensingRadius", "number"),
                prop("energyPerDistance", "number"),
                prop("payloadCapacity", "number")
        ));
        schemas.put("RechargeParticipantRequest", objectWithProps(
                prop("targetBattery", "number")
        ));
        schemas.put("WorkerAssignmentsResponse", objectWithProps(
                propRef("participant", "LiveParticipantView"),
                propArrayRef("assignedTasks", "LiveTaskView"),
                propArray("recentSubmissions", "object")
        ));
        schemas.put("SensorIngestRequest", objectWithProps(
                prop("deviceId", "string"),
                prop("sensorType", "string"),
                prop("value", "number"),
                prop("timestamp", "integer"),
                prop("taskId", "string")
        ));
        schemas.put("SensorIngestResult", objectWithProps(
                prop("status", "string"),
                prop("reason", "string"),
                prop("data", "object"),
                prop("accepted", "boolean")
        ));
        schemas.put("SensorSummary", objectWithProps(
                prop("deviceId", "string"),
                prop("sensorType", "string"),
                prop("windowStart", "integer"),
                prop("windowEnd", "integer"),
                prop("count", "integer"),
                prop("min", "number"),
                prop("max", "number"),
                prop("mean", "number"),
                prop("latest", "number"),
                prop("latestTimestamp", "integer")
        ));
        schemas.put("ActiveAlgorithmRequest", objectWithProps(
                prop("algorithm", "string")
        ));
        schemas.put("ActiveAlgorithmResponse", objectWithProps(
                prop("activeAlgorithm", "string"),
                prop("metadata", "object")
        ));
        schemas.put("HybridPresetRequest", objectWithProps(
                prop("preset", "string"),
                prop("seed", "integer"),
                prop("tasks", "integer"),
                prop("participants", "integer"),
                prop("clearExisting", "boolean")
        ));
        schemas.put("HybridSpawnRequest", objectWithProps(
                prop("count", "integer"),
                prop("seed", "integer"),
                prop("maliciousRatio", "number"),
                prop("minReliability", "number"),
                prop("maxReliability", "number"),
                prop("nodeType", "string")
        ));
        schemas.put("HybridStepRequest", objectWithProps(
                prop("seed", "integer"),
                prop("autoDispatch", "boolean"),
                prop("autoEvaluate", "boolean"),
                prop("evaluationMethod", "string")
        ));
        schemas.put("HybridStepResponse", objectWithProps(
                prop("stepNumber", "integer"),
                prop("movedWorkers", "integer"),
                prop("newSubmissions", "integer"),
                prop("dropouts", "integer"),
                prop("evaluatedTasks", "integer"),
                propRef("snapshot", "SystemSnapshotResponse")
        ));
        schemas.put("BenchmarkRunRequest", objectWithProps(
                propArray("algorithms", "string"),
                prop("preset", "string"),
                prop("dataset", "string"),
                prop("useCurrentCanvas", "boolean"),
                prop("seed", "integer"),
                prop("seedCount", "integer"),
                prop("timeSlots", "integer"),
                prop("enableReliability", "boolean"),
                prop("enableNoise", "boolean"),
                prop("metric", "string")
        ));
        schemas.put("BenchmarkRunResponse", objectWithProps(
                prop("scenarioName", "string"),
                prop("seed", "integer"),
                propArray("seeds", "integer"),
                propArray("results", "object"),
                propArray("aggregatedResults", "object"),
                prop("markdown", "string"),
                prop("csv", "string"),
                prop("latex", "string"),
                prop("bibtex", "string"),
                prop("svg", "string")
        ));
        schemas.put("DatasetSummary", objectWithProps(
                prop("id", "string"),
                prop("name", "string"),
                prop("format", "string"),
                prop("description", "string"),
                prop("sampleResource", "string"),
                prop("participantCount", "integer"),
                prop("taskCount", "integer"),
                prop("timeSlots", "integer"),
                prop("recordCount", "integer")
        ));
        schemas.put("DatasetImportRequest", objectWithProps(
                prop("sampleId", "string"),
                prop("format", "string"),
                prop("rawContent", "string"),
                prop("scenarioName", "string"),
                prop("maxTasks", "integer"),
                prop("maxParticipants", "integer"),
                prop("timeSlots", "integer"),
                prop("taskRadius", "number"),
                prop("seed", "integer"),
                prop("loadToCanvas", "boolean"),
                prop("clearExisting", "boolean")
        ));
        schemas.put("DatasetImportResponse", objectWithProps(
                prop("datasetId", "string"),
                prop("format", "string"),
                prop("scenario", "object"),
                prop("loadedToCanvas", "boolean"),
                propRef("snapshot", "SystemSnapshotResponse")
        ));
        schemas.put("ParameterSweepRequest", objectWithProps(
                prop("parameter", "string"),
                propArray("values", "number"),
                propArray("algorithms", "string"),
                prop("preset", "string"),
                prop("dataset", "string"),
                prop("useCurrentCanvas", "boolean"),
                prop("seed", "integer"),
                prop("seedsPerPoint", "integer"),
                prop("timeSlots", "integer"),
                prop("enableReliability", "boolean"),
                prop("enableNoise", "boolean"),
                prop("metric", "string")
        ));
        schemas.put("ParameterSweepResponse", objectWithProps(
                prop("report", "object"),
                prop("metric", "string"),
                prop("markdown", "string"),
                prop("csv", "string"),
                prop("latex", "string"),
                prop("bibtex", "string"),
                prop("svg", "string"),
                prop("svgByMetric", "object"),
                prop("latexByMetric", "object")
        ));
        schemas.put("AgentChatRequest", objectWithProps(
                prop("prompt", "string"),
                propArray("images", "string"),
                prop("resetMemo", "boolean"),
                prop("baseUrl", "string"),
                prop("apiKey", "string"),
                prop("model", "string"),
                prop("language", "string"),
                prop("maxSteps", "integer"),
                prop("workspaceMode", "string"),
                prop("activeRoute", "string"),
                prop("selectedTaskId", "string"),
                prop("sessionId", "string")
        ));
        schemas.put("AgentToolStep", objectWithProps(
                prop("stepIndex", "integer"),
                prop("toolName", "string"),
                prop("arguments", "object"),
                prop("success", "boolean"),
                prop("summary", "string"),
                prop("durationMs", "integer")
        ));
        schemas.put("AgentChatResponse", objectWithProps(
                prop("reply", "string"),
                prop("recommendedAlgorithm", "string"),
                prop("memoHit", "boolean"),
                prop("memoHits", "integer"),
                prop("toolUsed", "string"),
                prop("actionResult", "object"),
                propArrayRef("toolSteps", "AgentToolStep"),
                prop("stateChanged", "boolean"),
                prop("usedLlm", "boolean"),
                prop("mode", "string")
        ));
        schemas.put("CitedPaperInfo", objectWithProps(
                prop("algorithmName", "string"),
                prop("citeKey", "string"),
                prop("paperTitle", "string"),
                prop("authors", "string"),
                prop("venue", "string"),
                prop("year", "integer")
        ));
        schemas.put("ExperimentAnalysisRequest", objectWithProps(
                prop("sourceType", "string"),
                prop("language", "string"),
                prop("focusMetric", "string"),
                prop("title", "string"),
                prop("payload", "object"),
                prop("baseUrl", "string"),
                prop("apiKey", "string"),
                prop("model", "string")
        ));
        schemas.put("ExperimentAnalysisResponse", objectWithProps(
                prop("sourceType", "string"),
                prop("language", "string"),
                prop("title", "string"),
                prop("executiveSummary", "string"),
                propArray("keyFindings", "string"),
                prop("latexDiscussionSnippet", "string"),
                prop("markdownReport", "string"),
                propArrayRef("citedPapers", "CitedPaperInfo"),
                prop("usedLlm", "boolean"),
                prop("groundedMetrics", "object")
        ));
        schemas.put("PrivacyConfigRequest", objectWithProps(
                prop("enabled", "boolean"),
                prop("epsilon", "number"),
                prop("seed", "integer")
        ));
        schemas.put("ParticipantPrivacyOverlay", objectWithProps(
                prop("participantId", "string"),
                prop("displayName", "string"),
                prop("nodeType", "string"),
                prop("trueX", "number"),
                prop("trueY", "number"),
                prop("perturbedX", "number"),
                prop("perturbedY", "number"),
                prop("perturbationDistance", "number")
        ));
        schemas.put("PrivacyConfigResponse", objectWithProps(
                prop("enabled", "boolean"),
                prop("epsilon", "number"),
                prop("seed", "integer"),
                prop("expectedPerturbationDistance", "number"),
                prop("meanPerturbationDistance", "number"),
                prop("maxPerturbationDistance", "number"),
                propArrayRef("overlays", "ParticipantPrivacyOverlay")
        ));
        schemas.put("PrivacyTradeoffRequest", objectWithProps(
                propArray("epsilons", "number"),
                prop("algorithm", "string"),
                prop("preset", "string"),
                prop("seed", "integer"),
                prop("seedsPerPoint", "integer")
        ));
        schemas.put("PrivacyTradeoffPoint", objectWithProps(
                prop("epsilon", "number"),
                prop("theoreticalMeanPerturbation", "number"),
                prop("meanPerturbationDistance", "number"),
                prop("completionRate", "number"),
                prop("totalTravelDistance", "number"),
                prop("travelOverheadRatio", "number")
        ));
        schemas.put("PrivacyTradeoffResponse", objectWithProps(
                prop("algorithm", "string"),
                prop("preset", "string"),
                prop("seed", "integer"),
                prop("seedsPerPoint", "integer"),
                propArrayRef("points", "PrivacyTradeoffPoint"),
                prop("svg", "string")
        ));
        schemas.put("IncentiveEvaluateRequest", objectWithProps(
                prop("budgetLimit", "number"),
                prop("taskId", "string"),
                prop("useCurrentParticipants", "boolean"),
                prop("seed", "integer"),
                prop("participantCount", "integer")
        ));
        schemas.put("IncentiveMechanismSummary", objectWithProps(
                prop("mechanismName", "string"),
                prop("winnerCount", "integer"),
                prop("totalPayment", "number"),
                prop("totalValue", "number"),
                prop("budgetUtilization", "number"),
                prop("budgetFeasible", "boolean"),
                prop("platformUtility", "number"),
                prop("totalWorkerUtility", "number"),
                prop("avgWorkerUtility", "number"),
                prop("irSatisfactionRate", "number"),
                prop("maxTruthfulnessRegret", "number"),
                prop("avgTruthfulnessRegret", "number"),
                prop("truthfulnessPassRate", "number"),
                prop("incentiveCompatible", "boolean")
        ));
        schemas.put("IncentiveEvaluateResponse", objectWithProps(
                prop("budgetLimit", "number"),
                prop("bidderCount", "integer"),
                prop("source", "string"),
                propArrayRef("mechanisms", "IncentiveMechanismSummary"),
                prop("svg", "string")
        ));
        schemas.put("LanAddressInfo", objectWithProps(
                prop("interfaceName", "string"),
                prop("displayName", "string"),
                prop("ip", "string"),
                prop("recommended", "boolean"),
                prop("workerUrl", "string"),
                prop("consoleUrl", "string")
        ));
        schemas.put("NetworkInfoResponse", objectWithProps(
                prop("scheme", "string"),
                prop("port", "integer"),
                prop("httpsEnabled", "boolean"),
                prop("authEnabled", "boolean"),
                prop("primaryIp", "string"),
                propArrayRef("lanAddresses", "LanAddressInfo"),
                prop("recommendedWorkerUrl", "string"),
                prop("recommendedConsoleUrl", "string"),
                prop("localhostWorkerUrl", "string")
        ));
        schemas.put("AuthStatusResponse", objectWithProps(
                prop("enabled", "boolean"),
                prop("authenticated", "boolean"),
                prop("headerName", "string"),
                prop("queryParamName", "string"),
                prop("needsBootstrap", "boolean"),
                prop("authMode", "string"),
                prop("registrationOpen", "boolean"),
                prop("allowMemberSelfPublish", "boolean"),
                prop("lockAuthSettings", "boolean"),
                prop("autoSandbox", "boolean"),
                prop("user", "object")
        ));
        schemas.put("MediaUploadRequest", objectWithProps(
                prop("participantId", "string"),
                prop("taskId", "string"),
                prop("fileName", "string"),
                prop("contentType", "string"),
                prop("dataBase64", "string"),
                prop("width", "integer"),
                prop("height", "integer"),
                prop("caption", "string")
        ));
        schemas.put("MediaItemView", objectWithProps(
                prop("id", "string"),
                prop("taskId", "string"),
                prop("participantId", "string"),
                prop("fileName", "string"),
                prop("contentType", "string"),
                prop("sizeBytes", "integer"),
                prop("width", "integer"),
                prop("height", "integer"),
                prop("caption", "string"),
                prop("createdAt", "integer"),
                prop("url", "string")
        ));
        schemas.put("TrajectoryPoint", objectWithProps(
                prop("participantId", "string"),
                prop("x", "number"),
                prop("y", "number"),
                prop("lat", "number"),
                prop("lng", "number"),
                prop("accuracy", "number"),
                prop("speed", "number"),
                prop("source", "string"),
                prop("timestamp", "integer")
        ));
        schemas.put("TrajectoryPointRequest", objectWithProps(
                prop("x", "number"),
                prop("y", "number"),
                prop("lat", "number"),
                prop("lng", "number"),
                prop("accuracy", "number"),
                prop("speed", "number"),
                prop("timestamp", "integer"),
                prop("source", "string"),
                prop("updateLocation", "boolean")
        ));
        schemas.put("TrajectoryReportResponse", objectWithProps(
                prop("participantId", "string"),
                propRef("point", "TrajectoryPoint"),
                prop("totalPoints", "integer"),
                propRef("participant", "LiveParticipantView")
        ));
        schemas.put("ParticipantTrajectoryResponse", objectWithProps(
                prop("participantId", "string"),
                prop("participantName", "string"),
                prop("nodeType", "string"),
                prop("kind", "string"),
                prop("pointCount", "integer"),
                propArrayRef("points", "TrajectoryPoint")
        ));
        schemas.put("AllTrajectoriesResponse", objectWithProps(
                prop("totalParticipantsWithTrajectories", "integer"),
                prop("totalPoints", "integer"),
                propArrayRef("trajectories", "ParticipantTrajectoryResponse")
        ));
        schemas.put("CandidateCheckDetail", objectWithProps(
                prop("participantId", "string"),
                prop("participantName", "string"),
                prop("eligible", "boolean"),
                propArray("reasons", "string")
        ));
        schemas.put("UnassignedDiagnostic", objectWithProps(
                prop("taskId", "string"),
                prop("taskTitle", "string"),
                prop("reasonCode", "string"),
                prop("summary", "string"),
                propArrayRef("candidateDetails", "CandidateCheckDetail")
        ));
        schemas.put("ManualAssignRequest", objectWithProps(
                propArray("participantIds", "string"),
                prop("force", "boolean"),
                prop("note", "string")
        ));
        schemas.put("WorkerClaimRequest", objectWithProps(
                prop("participantId", "string")
        ));
        schemas.put("WorkerRespondRequest", objectWithProps(
                prop("participantId", "string"),
                prop("action", "string"),
                prop("reason", "string")
        ));
        schemas.put("SubmissionReviewRequest", objectWithProps(
                prop("decision", "string"),
                prop("reason", "string"),
                prop("credibilityDelta", "number"),
                prop("reviewer", "string")
        ));
        schemas.put("SubmissionReviewRecord", objectWithProps(
                prop("reviewId", "string"),
                prop("campaignId", "string"),
                prop("taskId", "string"),
                prop("submissionId", "string"),
                prop("participantId", "string"),
                prop("decision", "string"),
                prop("reason", "string"),
                prop("credibilityDelta", "number"),
                prop("distanceToTask", "number"),
                prop("distanceWarning", "boolean"),
                prop("reviewer", "string"),
                prop("reviewedAt", "integer")
        ));
        schemas.put("SettleTaskRequest", objectWithProps(
                prop("distributeRewards", "boolean"),
                prop("note", "string")
        ));
        schemas.put("CloseTaskRequest", objectWithProps(
                prop("reason", "string")
        ));
        schemas.put("CampaignSummary", objectWithProps(
                prop("campaignId", "string"),
                prop("name", "string"),
                prop("description", "string"),
                prop("status", "string"),
                prop("createdAt", "integer"),
                prop("archivedAt", "integer"),
                prop("taskCount", "integer"),
                prop("completedTaskCount", "integer"),
                prop("submissionCount", "integer"),
                prop("totalRewardPaid", "number")
        ));
        schemas.put("CampaignDetail", objectWithProps(
                prop("campaignId", "string"),
                prop("name", "string"),
                prop("description", "string"),
                prop("status", "string"),
                prop("createdAt", "integer"),
                prop("archivedAt", "integer"),
                prop("taskCount", "integer"),
                prop("completedTaskCount", "integer"),
                prop("submissionCount", "integer"),
                prop("totalRewardPaid", "number"),
                propRef("snapshot", "SystemSnapshotResponse"),
                propArrayRef("mediaItems", "MediaItemView"),
                propArrayRef("reviews", "SubmissionReviewRecord"),
                propArrayRef("experimentRuns", "ExperimentRunRecord")
        ));
        schemas.put("ArchiveCampaignRequest", objectWithProps(
                prop("name", "string"),
                prop("description", "string"),
                prop("keepHumanWorkers", "boolean")
        ));
        schemas.put("ArchiveCampaignResponse", objectWithProps(
                propRef("archivedCampaign", "CampaignSummary"),
                propRef("activeCampaign", "CampaignSummary"),
                propRef("snapshot", "SystemSnapshotResponse")
        ));
        schemas.put("WorkerProfileResponse", objectWithProps(
                prop("participantId", "string"),
                prop("displayName", "string"),
                prop("nodeType", "string"),
                propArray("skills", "string"),
                prop("cumulativeCredibility", "number"),
                prop("cumulativeReliability", "number"),
                prop("cumulativeReward", "number"),
                prop("totalCompletedTasks", "integer"),
                prop("totalApprovedSubmissions", "integer"),
                prop("totalRejectedSubmissions", "integer"),
                prop("firstSeenAt", "integer"),
                prop("lastSeenAt", "integer")
        ));
        schemas.put("ExperimentRunRecord", objectWithProps(
                prop("runId", "string"),
                prop("campaignId", "string"),
                prop("kind", "string"),
                prop("title", "string"),
                prop("summaryJson", "string"),
                prop("summary", "object"),
                prop("createdAt", "integer")
        ));
        schemas.put("AgentStatusResponse", objectWithProps(
                prop("serverLlmConfigured", "boolean"),
                prop("ragProxyConfigured", "boolean"),
                prop("configuredModel", "string"),
                prop("configuredBaseUrl", "string"),
                prop("defaultMode", "string"),
                prop("memoEntryCount", "integer"),
                prop("totalTools", "integer")
        ));
        schemas.put("WorkspaceRecord", objectWithProps(
                prop("workspaceId", "string"),
                prop("name", "string"),
                prop("slug", "string"),
                prop("description", "string"),
                prop("defaultWorkspace", "boolean"),
                prop("createdAt", "integer"),
                prop("updatedAt", "integer"),
                prop("taskCount", "integer"),
                prop("campaignCount", "integer")
        ));
        schemas.put("CreateWorkspaceRequest", objectWithProps(
                prop("name", "string"),
                prop("slug", "string"),
                prop("description", "string")
        ));
        schemas.put("AppApiKeyView", objectWithProps(
                prop("keyId", "string"),
                prop("workspaceId", "string"),
                prop("name", "string"),
                prop("keyPrefix", "string"),
                prop("role", "string"),
                propArray("scopes", "string"),
                prop("enabled", "boolean"),
                prop("createdAt", "integer"),
                prop("lastUsedAt", "integer"),
                prop("expiresAt", "integer")
        ));
        schemas.put("CreateApiKeyRequest", objectWithProps(
                prop("workspaceId", "string"),
                prop("name", "string"),
                prop("role", "string"),
                propArray("scopes", "string"),
                prop("expiresInDays", "integer")
        ));
        schemas.put("CreateApiKeyResponse", objectWithProps(
                propRef("apiKey", "AppApiKeyView"),
                prop("plaintextKey", "string")
        ));
        schemas.put("MediaStorageStatusView", objectWithProps(
                prop("storageType", "string"),
                prop("endpoint", "string"),
                prop("bucket", "string"),
                prop("region", "string"),
                prop("keyPrefix", "string"),
                prop("healthy", "boolean")
        ));
        schemas.put("ActuatorHealthResponse", objectWithProps(
                prop("status", "string"),
                prop("components", "object")
        ));
        schemas.put("RateLimitExceededResponse", objectWithProps(
                prop("error", "string"),
                prop("bucket", "string"),
                prop("retryAfterSeconds", "integer")
        ));

        // v1.8.0 Field-to-Dataset Schemas
        schemas.put("AnnotationBox", objectWithProps(
                prop("id", "string"),
                prop("label", "string"),
                prop("x", "number"),
                prop("y", "number"),
                prop("width", "number"),
                prop("height", "number"),
                prop("confidence", "number"),
                prop("annotatedBy", "string"),
                prop("annotatedAt", "integer")
        ));
        schemas.put("SaveAnnotationsRequest", objectWithProps(
                propArrayRef("annotations", "AnnotationBox"),
                prop("reviewer", "string")
        ));
        schemas.put("SubmitAppealRequest", objectWithProps(
                prop("participantId", "string"),
                prop("reason", "string")
        ));
        schemas.put("ResolveAppealRequest", objectWithProps(
                prop("decision", "string"),
                prop("note", "string"),
                prop("reviewer", "string"),
                prop("restoreCredibility", "boolean")
        ));
        schemas.put("PayoutBatchItem", objectWithProps(
                prop("participantId", "string"),
                prop("displayName", "string"),
                prop("workerTier", "string"),
                prop("approvedCount", "integer"),
                propArray("taskIds", "string"),
                propArray("submissionIds", "string"),
                prop("totalReward", "number"),
                prop("payoutMethod", "string"),
                prop("accountName", "string"),
                prop("accountMasked", "string"),
                prop("bankOrSchoolUnit", "string"),
                prop("qrMediaId", "string"),
                prop("qrMediaUrl", "string")
        ));
        schemas.put("PayoutBatchRecord", objectWithProps(
                prop("batchId", "string"),
                prop("workspaceId", "string"),
                prop("campaignId", "string"),
                prop("title", "string"),
                prop("notes", "string"),
                prop("status", "string"),
                prop("createdBy", "string"),
                prop("createdAt", "integer"),
                prop("paidAt", "integer"),
                prop("paidBy", "string"),
                prop("workerCount", "integer"),
                prop("submissionCount", "integer"),
                prop("totalAmount", "number"),
                propArrayRef("items", "PayoutBatchItem"),
                prop("gatewayId", "string"),
                prop("idempotencyKey", "string"),
                prop("approvedBy", "string"),
                prop("approvedAt", "integer"),
                prop("receiptMediaId", "string"),
                prop("receiptMediaUrl", "string"),
                prop("gatewayTxId", "string"),
                prop("failureReason", "string"),
                propArray("withdrawalRequestIds", "string")
        ));
        schemas.put("CreatePayoutBatchRequest", objectWithProps(
                prop("workspaceId", "string"),
                prop("title", "string"),
                prop("notes", "string"),
                prop("createdBy", "string"),
                propArray("withdrawalRequestIds", "string"),
                prop("gatewayId", "string")
        ));
        schemas.put("MarkPayoutBatchPaidRequest", objectWithProps(
                prop("paidBy", "string"),
                prop("notes", "string")
        ));

        // v1.8.2 UX & Global RBAC Schemas
        schemas.put("DeleteParticipantResponse", objectWithProps(
                prop("deleted", "boolean"),
                prop("participantId", "string"),
                prop("purgedProfile", "boolean"),
                propArray("releasedTaskIds", "string"),
                prop("removedEdgeCount", "integer")
        ));
        schemas.put("UpdateTaskRequest", objectWithProps(
                prop("title", "string"),
                prop("description", "string"),
                prop("rewardPool", "number"),
                prop("geofenceMeters", "number"),
                prop("minSubmissions", "integer"),
                prop("slaMinutes", "integer"),
                prop("openForClaim", "boolean"),
                prop("requireWatermark", "boolean"),
                prop("requireSecondReview", "boolean"),
                prop("verificationMode", "string"),
                prop("minWorkerTier", "string"),
                propArray("requiredSkills", "string"),
                propArray("annotationLabels", "string"),
                prop("latitude", "number"),
                prop("longitude", "number")
        ));
        schemas.put("BatchTaskActionRequest", objectWithProps(
                prop("action", "string"),
                propArray("taskIds", "string"),
                prop("algorithm", "string"),
                prop("closeReason", "string")
        ));
        schemas.put("BatchTaskActionResponse", objectWithProps(
                prop("action", "string"),
                prop("requestedCount", "integer"),
                prop("succeededCount", "integer"),
                propArray("failedTaskIds", "string"),
                prop("message", "string")
        ));
        schemas.put("AuthSettingsRequest", objectWithProps(
                prop("enabled", "boolean"),
                prop("workerInviteCode", "string"),
                prop("allowMemberSelfPublish", "boolean")
        ));
        schemas.put("DemoSeedResponse", objectWithProps(
                prop("workerCount", "integer"),
                prop("taskCount", "integer"),
                prop("submissionCount", "integer"),
                prop("message", "string"),
                propRef("snapshot", "SystemSnapshotResponse")
        ));
        schemas.put("DemoClearRequest", objectWithProps(
                prop("clearVirtualOnly", "boolean"),
                prop("clearAll", "boolean")
        ));
        schemas.put("DemoClearResponse", objectWithProps(
                prop("removedParticipants", "integer"),
                prop("removedTasks", "integer"),
                prop("message", "string"),
                propRef("snapshot", "SystemSnapshotResponse")
        ));

        // v1.8.3 Milestone 15 Governance, Recycle Bin, Audit Logs & Auto-Sandbox Schemas
        schemas.put("PurgeTaskResponse", objectWithProps(
                prop("taskId", "string"),
                prop("purged", "boolean")
        ));
        schemas.put("AuditLogRecord", objectWithProps(
                prop("auditId", "string"),
                prop("workspaceId", "string"),
                prop("actorUserId", "string"),
                prop("actorUsername", "string"),
                prop("actorRole", "string"),
                prop("action", "string"),
                prop("targetType", "string"),
                prop("targetId", "string"),
                prop("summary", "string"),
                prop("clientIp", "string"),
                prop("createdAt", "integer")
        ));
        schemas.put("SandboxStatusResponse", objectWithProps(
                prop("autoSandbox", "boolean"),
                prop("lockAuthSettings", "boolean"),
                prop("sandboxTtlHours", "integer"),
                prop("activeSandboxCount", "integer"),
                prop("currentWorkspaceId", "string"),
                prop("isGuestWorkspace", "boolean"),
                prop("expiresAt", "integer")
        ));
        schemas.put("SandboxSessionRequest", objectWithProps(
                prop("seedDemo", "boolean"),
                prop("resetExisting", "boolean"),
                prop("existingWorkspaceId", "string")
        ));
        schemas.put("SandboxSessionResponse", objectWithProps(
                prop("workspaceId", "string"),
                prop("name", "string"),
                prop("createdAt", "integer"),
                prop("expiresAt", "integer"),
                prop("ttlHours", "integer"),
                prop("seeded", "boolean"),
                prop("autoSandbox", "boolean"),
                prop("lockAuthSettings", "boolean"),
                prop("invitePath", "string"),
                prop("message", "string")
        ));

        // v1.8.3 Milestone 16 Payout Profiles, Electronic Wallet, Withdrawals & Pluggable Gateway SPI Schemas
        schemas.put("WorkerPayoutProfileView", objectWithProps(
                prop("participantId", "string"),
                prop("workspaceId", "string"),
                prop("payoutMethod", "string"),
                prop("accountName", "string"),
                prop("accountMasked", "string"),
                prop("hasAccountNumber", "boolean"),
                prop("bankOrSchoolUnit", "string"),
                prop("qrMediaId", "string"),
                prop("qrMediaUrl", "string"),
                prop("updatedAt", "integer"),
                prop("configured", "boolean")
        ));
        schemas.put("UpdatePayoutProfileRequest", objectWithProps(
                prop("workspaceId", "string"),
                prop("payoutMethod", "string"),
                prop("accountName", "string"),
                prop("accountNumber", "string"),
                prop("bankOrSchoolUnit", "string"),
                prop("qrMediaId", "string")
        ));
        schemas.put("WalletLedgerItem", objectWithProps(
                prop("entryId", "string"),
                prop("type", "string"),
                prop("status", "string"),
                prop("amountCny", "number"),
                prop("taskId", "string"),
                prop("taskTitle", "string"),
                prop("submissionId", "string"),
                prop("payoutBatchId", "string"),
                prop("gatewayId", "string"),
                prop("gatewayTxId", "string"),
                prop("receiptMediaId", "string"),
                prop("receiptMediaUrl", "string"),
                prop("note", "string"),
                prop("timestamp", "integer")
        ));
        schemas.put("WithdrawalRequestView", objectWithProps(
                prop("requestId", "string"),
                prop("workspaceId", "string"),
                prop("participantId", "string"),
                prop("participantName", "string"),
                prop("displayName", "string"),
                prop("amountCny", "number"),
                prop("status", "string"),
                prop("payoutBatchId", "string"),
                prop("note", "string"),
                prop("createdAt", "integer"),
                prop("processedAt", "integer"),
                prop("processedBy", "string"),
                prop("receiptMediaId", "string"),
                prop("receiptMediaUrl", "string"),
                prop("payoutMethod", "string"),
                prop("accountName", "string"),
                prop("accountMasked", "string"),
                prop("qrMediaId", "string"),
                prop("qrMediaUrl", "string")
        ));
        schemas.put("WorkerWalletView", objectWithProps(
                prop("participantId", "string"),
                prop("workspaceId", "string"),
                prop("displayName", "string"),
                prop("frozenPendingReviewCny", "number"),
                prop("availableBalanceCny", "number"),
                prop("batchedPendingPayoutCny", "number"),
                prop("pendingWithdrawalCny", "number"),
                prop("paidTotalCny", "number"),
                prop("totalEarnedCny", "number"),
                propRef("payoutProfile", "WorkerPayoutProfileView"),
                propArrayRef("ledger", "WalletLedgerItem"),
                propArrayRef("withdrawals", "WithdrawalRequestView"),
                prop("generatedAt", "integer")
        ));
        schemas.put("CreateWithdrawalRequest", objectWithProps(
                prop("workspaceId", "string"),
                prop("participantId", "string"),
                prop("amountCny", "number"),
                prop("note", "string")
        ));
        schemas.put("RejectWithdrawalRequest", objectWithProps(
                prop("reason", "string"),
                prop("note", "string"),
                prop("processedBy", "string")
        ));
        schemas.put("PayoutGatewayCapabilitiesView", objectWithProps(
                prop("singleLimitCny", "number"),
                prop("dailyLimitCny", "number"),
                prop("requiresRbac", "boolean"),
                prop("requiresDualApproval", "boolean"),
                prop("supportsAsyncQuery", "boolean"),
                propArray("supportedMethods", "string")
        ));
        schemas.put("PayoutRiskConfigView", objectWithProps(
                prop("authEnabled", "boolean"),
                prop("singleLimitCny", "number"),
                prop("dailyLimitCny", "number"),
                prop("requireDualApproval", "boolean"),
                prop("todayDisbursedCny", "number"),
                prop("remainingDailyLimitCny", "number")
        ));
        schemas.put("PayoutGatewayView", objectWithProps(
                prop("gatewayId", "string"),
                prop("displayName", "string"),
                prop("liveMoney", "boolean"),
                prop("configured", "boolean"),
                prop("description", "string"),
                propRef("capabilities", "PayoutGatewayCapabilitiesView"),
                propRef("riskConfig", "PayoutRiskConfigView"),
                prop("singleLimitCny", "number"),
                prop("dailyLimitCny", "number"),
                prop("requiresRbac", "boolean"),
                prop("requiresDualApproval", "boolean"),
                prop("supportsAsyncCallback", "boolean")
        ));
        schemas.put("ApprovePayoutBatchRequest", objectWithProps(
                prop("approvedBy", "string"),
                prop("note", "string"),
                prop("singleAdminConfirmToken", "string")
        ));
        schemas.put("ExecutePayoutBatchRequest", objectWithProps(
                prop("gatewayId", "string"),
                prop("idempotencyKey", "string"),
                prop("executedBy", "string"),
                prop("singleAdminConfirmToken", "string"),
                prop("notes", "string")
        ));
        schemas.put("PayoutDispatchResult", objectWithProps(
                prop("success", "boolean"),
                prop("status", "string"),
                prop("gatewayId", "string"),
                prop("idempotencyKey", "string"),
                prop("gatewayTxId", "string"),
                prop("message", "string"),
                prop("failureReason", "string"),
                prop("dispatchedAt", "integer")
        ));
        schemas.put("ExecutePayoutBatchResponse", objectWithProps(
                prop("batchId", "string"),
                prop("status", "string"),
                prop("gatewayId", "string"),
                prop("idempotencyKey", "string"),
                prop("gatewayTxId", "string"),
                prop("idempotentReplay", "boolean"),
                prop("dispatchMessage", "string"),
                propRef("batch", "PayoutBatchRecord"),
                propRef("dispatchResult", "PayoutDispatchResult"),
                propArray("statusTransitions", "string")
        ));
        schemas.put("AttachReceiptRequest", objectWithProps(
                prop("receiptMediaId", "string"),
                prop("notes", "string"),
                prop("uploadedBy", "string")
        ));

        Map<String, Object> securitySchemes = new LinkedHashMap<>();
        Map<String, Object> apiKeyAuth = new LinkedHashMap<>();
        apiKeyAuth.put("type", "apiKey");
        apiKeyAuth.put("in", "header");
        apiKeyAuth.put("name", "X-CrowdOS-Api-Key");
        apiKeyAuth.put("description", "Scoped developer API key (crdos_live_*)");
        securitySchemes.put("ApiKeyAuth", apiKeyAuth);

        Map<String, Object> bearerAuth = new LinkedHashMap<>();
        bearerAuth.put("type", "http");
        bearerAuth.put("scheme", "bearer");
        bearerAuth.put("bearerFormat", "JWT");
        securitySchemes.put("BearerAuth", bearerAuth);

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("WorkspaceHeader", OpenApiSpecBuilder.headerParam(
                "X-CrowdOS-Workspace", "Target project workspace ID (defaults to ws-default)", false));
        parameters.put("ApiKeyHeader", OpenApiSpecBuilder.headerParam(
                "X-CrowdOS-Api-Key", "Scoped developer API key (crdos_live_*)", false));

        Map<String, Object> headers = new LinkedHashMap<>();
        headers.put("X-RateLimit-Limit", responseHeader(
                "Maximum requests per minute allowed for the matched traffic bucket (AUTH, UPLOAD, or API)", "integer"));
        headers.put("X-RateLimit-Remaining", responseHeader(
                "Approximate remaining token-bucket allowance for the caller IP in the current window", "integer"));
        headers.put("Retry-After", responseHeader(
                "Minimum seconds to wait before retrying after an HTTP 429 rate-limit response", "integer"));

        Map<String, Object> components = new LinkedHashMap<>();
        components.put("schemas", schemas);
        components.put("securitySchemes", securitySchemes);
        components.put("parameters", parameters);
        components.put("headers", headers);
        return components;
    }

    private static Map<String, Object> responseHeader(String description, String type) {
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("description", description);
        header.put("schema", simpleType(type));
        return header;
    }

    private static Map<String, Object> schemaRef(String schemaName) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("$ref", "#/components/schemas/" + schemaName);
        return ref;
    }

    private static Map<String, Object> arrayOfRef(String schemaName) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "array");
        schema.put("items", schemaRef(schemaName));
        return schema;
    }

    private static Map<String, Object> simpleType(String type) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", type);
        return schema;
    }

    private static Map<String, Object> objectWithProps(PropDef... props) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        Map<String, Object> properties = new LinkedHashMap<>();
        for (PropDef prop : props) {
            properties.put(prop.name, prop.schema);
        }
        schema.put("properties", properties);
        return schema;
    }

    private static PropDef prop(String name, String type) {
        return new PropDef(name, simpleType(type));
    }

    private static PropDef propRef(String name, String refName) {
        return new PropDef(name, schemaRef(refName));
    }

    private static PropDef propArray(String name, String itemType) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "array");
        schema.put("items", simpleType(itemType));
        return new PropDef(name, schema);
    }

    private static PropDef propArrayRef(String name, String refName) {
        return new PropDef(name, arrayOfRef(refName));
    }

    private static final class PropDef {
        private final String name;
        private final Map<String, Object> schema;

        private PropDef(String name, Map<String, Object> schema) {
            this.name = name;
            this.schema = schema;
        }
    }
}
