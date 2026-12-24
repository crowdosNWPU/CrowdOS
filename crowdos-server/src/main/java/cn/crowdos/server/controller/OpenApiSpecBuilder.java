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
package cn.crowdos.server.controller;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Package-private builder producing a lightweight, valid OpenAPI 3.0.3 document
 * covering every {@code /api/v1/*} endpoint exposed by {@code crowdos-server}
 * and {@code crowdos-aaas}.
 */
final class OpenApiSpecBuilder {

    private static final String OPENAPI_VERSION = "3.0.3";
    private static final String API_TITLE = "CrowdOS 2.1 Live Server API";
    private static final String API_VERSION = "1.7.0";

    private OpenApiSpecBuilder() {
    }

    static Map<String, Object> build() {
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("openapi", OPENAPI_VERSION);
        spec.put("info", buildInfo());
        spec.put("servers", buildServers());
        spec.put("tags", buildTags());
        spec.put("paths", buildPaths());
        spec.put("components", buildComponents());
        return Collections.unmodifiableMap(spec);
    }

    private static Map<String, Object> buildInfo() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("title", API_TITLE);
        info.put("version", API_VERSION);
        info.put("description",
                "REST and SSE API for CrowdOS live task orchestration, participant management, "
                        + "sensor ingestion, hybrid crowd simulation, TRO quality evaluation, "
                        + "benchmark lab, AI assistant, and Algorithm-as-a-Service (AaaS).");
        Map<String, Object> license = new LinkedHashMap<>();
        license.put("name", "Apache 2.0");
        license.put("url", "https://www.apache.org/licenses/LICENSE-2.0.html");
        info.put("license", license);
        return info;
    }

    private static List<Map<String, Object>> buildServers() {
        Map<String, Object> server = new LinkedHashMap<>();
        server.put("url", "/");
        server.put("description", "Current CrowdOS Server instance");
        return Collections.singletonList(server);
    }

    private static List<Map<String, Object>> buildTags() {
        List<Map<String, Object>> tags = new ArrayList<>();
        tags.add(tag("System", "Health checks, system snapshots, SSE event stream, and OpenAPI spec"));
        tags.add(tag("Tasks", "Live crowdsensing task lifecycle, dispatch, submissions, and TRO evaluation"));
        tags.add(tag("Participants & Sensors", "Participant management, assignments, and sensor data ingestion"));
        tags.add(tag("Algorithms", "Algorithm catalog, active algorithm selection, AaaS assignment, and auctions"));
        tags.add(tag("Hybrid Simulation", "Hybrid human/virtual crowd presets, worker spawning, and stepping"));
        tags.add(tag("Datasets & Experiments", "Real-world dataset samples/import and multi-seed parameter sensitivity sweeps"));
        tags.add(tag("Privacy & Incentives", "Geo-Indistinguishability location privacy controls, tradeoff curves, and IR/IC game-theoretic audits"));
        tags.add(tag("Field Deployment & Multimodal", "LAN network discovery, field passcode status, multimodal photo upload/retrieval, and GPS/simulated trajectories"));
        tags.add(tag("Campaigns & History", "Field collection campaign archiving, persistent cross-campaign human worker profiles, and experiment run history"));
        tags.add(tag("Paper OS (v1.5.0)", "TRAF polygon/polyline task decomposition, periodic patrol schedules, IRM cross-task data reuse & TSP bundling, Kernel InterruptManager SLA watchdog, and TRO IDW spatial heatmaps"));
        tags.add(tag("Open Ecosystem (v1.6.0)", "Multi-tenant workspaces, scoped developer API keys (X-CrowdOS-Api-Key), S3/MinIO object storage status, Gold Standard honeypots, and WorkerTier qualification gating"));
        tags.add(tag("Production Operations (v1.7.0)", "Spring Boot Actuator health & Prometheus business metrics, token-bucket API rate limiting (X-RateLimit-*, Retry-After), and baseline HTTP security headers"));
        tags.add(tag("Benchmark & Agent", "Multi-algorithm benchmarking and embedded CrowdBot / MeCo AI assistant"));
        return tags;
    }

    private static Map<String, Object> tag(String name, String description) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", name);
        map.put("description", description);
        return map;
    }

    private static Map<String, Object> buildPaths() {
        Map<String, Object> paths = new LinkedHashMap<>();

        // System endpoints
        paths.put("/api/v1/system/health", pathItem(
                "get", operation("System", "getSystemHealth", "Get server health and live runtime counters",
                        null, null,
                        responses("200", jsonResponse("Healthy server summary", schemaRef("SystemHealthResponse"))))
        ));
        paths.put("/api/v1/system/snapshot", pathItem(
                "get", operation("System", "getSystemSnapshot", "Get full point-in-time live system snapshot scoped by workspace",
                        Arrays.asList(
                                queryParam("workspaceId", "Optional workspace ID filter ('all' or '*' for all workspaces)", "string", false),
                                headerParam("X-CrowdOS-Workspace", "Optional active workspace identifier header", false),
                                headerParam("X-CrowdOS-Api-Key", "Optional scoped developer API key", false)
                        ), null,
                        responses("200", jsonResponse("System snapshot", schemaRef("SystemSnapshotResponse"))))
        ));
        paths.put("/api/v1/system/media-storage", pathItem(
                "get", operation("Open Ecosystem (v1.6.0)", "getMediaStorageStatus",
                        "Inspect active binary media storage provider status (LOCAL disk or S3/MinIO object storage)",
                        null, null,
                        responses("200", jsonResponse("Sanitized media storage status", schemaRef("MediaStorageStatusView"))))
        ));
        paths.put("/api/v1/events/stream", pathItem(
                "get", operation("System", "streamEvents", "Subscribe to real-time Server-Sent Events (SSE) stream",
                        null, null,
                        responses("200", sseResponse("Server-Sent Events stream of ServerEventPayload messages")))
        ));
        paths.put("/api/v1/openapi.json", pathItem(
                "get", operation("System", "getOpenApiSpec", "Get OpenAPI 3.0.3 specification for all /api/v1/* routes",
                        null, null,
                        responses("200", jsonResponse("OpenAPI 3.0.3 JSON document", objectSchema())))
        ));
        paths.put("/api/v1/system/qr.svg", pathItem(
                "get", operation("System", "renderQrSvg",
                        "Render an offline ISO/IEC 18004 QR code as image/svg+xml",
                        Arrays.asList(
                                queryParam("text", "Text or URL to encode as QR SVG", "string", true),
                                queryParam("size", "Optional SVG pixel size (default 220)", "integer", false),
                                queryParam("ecc", "Optional ECC level (L, M, Q, H; default M)", "string", false)
                        ),
                        null,
                        responses(
                                "200", binaryImageResponse("Standalone XML SVG QR code"),
                                "400", errorResponse("Blank or oversized QR text")))
        ));

        // Field Deployment & Multimodal endpoints (Milestone 6)
        paths.put("/api/v1/system/network-info", pathItem(
                "get", operation("Field Deployment & Multimodal", "getNetworkInfo",
                        "Detect active LAN IPv4 interfaces and build recommended HTTP/HTTPS worker onboarding URLs",
                        null, null,
                        responses("200", jsonResponse("Network discovery info", schemaRef("NetworkInfoResponse"))))
        ));
        paths.put("/api/v1/auth/status", pathItem(
                "get", operation("Field Deployment & Multimodal", "getAuthStatus",
                        "Check whether field passcode protection is active and whether the caller is authenticated",
                        Collections.singletonList(
                                queryParam("passcode", "Optional field passcode query parameter", "string", false)),
                        null,
                        responses("200", jsonResponse("Passcode authentication status", schemaRef("AuthStatusResponse"))))
        ));
        paths.put("/api/v1/media/upload", pathItem(
                "post", operation("Field Deployment & Multimodal", "uploadMedia",
                        "Upload a Base64-encoded compressed field photo (image/jpeg, image/png, image/webp <= 512 KB)",
                        null, jsonRequestBody(schemaRef("MediaUploadRequest"), true),
                        responses(
                                "201", jsonResponse("Stored media metadata", schemaRef("MediaItemView")),
                                "400", errorResponse("Invalid MIME type, Base64 payload, or size limit exceeded"),
                                "429", rateLimitResponse("Upload rate limit exceeded (UPLOAD bucket)")))
        ));
        paths.put("/api/v1/media", pathItem(
                "get", operation("Field Deployment & Multimodal", "listMedia",
                        "List uploaded media metadata in reverse chronological order with optional task/participant filters",
                        Arrays.asList(
                                queryParam("taskId", "Optional task identifier filter", "string", false),
                                queryParam("participantId", "Optional participant identifier filter", "string", false),
                                queryParam("limit", "Maximum items to return (default 50)", "integer", false)
                        ),
                        null,
                        responses("200", jsonResponse("Ordered list of media metadata", arrayOfRef("MediaItemView"))))
        ));
        paths.put("/api/v1/media/{id}", pathItem(
                "get", operation("Field Deployment & Multimodal", "getMediaBytes",
                        "Download raw binary image bytes for a stored media attachment",
                        Arrays.asList(
                                pathParam("id", "Media identifier"),
                                queryParam("passcode", "Optional field passcode when auth is enabled", "string", false)
                        ),
                        null,
                        responses(
                                "200", binaryImageResponse("Raw image bytes with nosniff and cache headers"),
                                "404", errorResponse("Media not found")))
        ));

        Map<String, Object> participantTrajectoryItem = new LinkedHashMap<>();
        participantTrajectoryItem.put("post", operation("Field Deployment & Multimodal", "recordParticipantTrajectory",
                "Record a GPS or simulated trajectory sample for a participant",
                Collections.singletonList(pathParam("id", "Participant identifier")),
                jsonRequestBody(schemaRef("TrajectoryPointRequest"), true),
                responses(
                        "201", jsonResponse("Trajectory point recorded", schemaRef("TrajectoryReportResponse")),
                        "400", errorResponse("Invalid coordinates or trajectory payload"),
                        "404", errorResponse("Participant not found"))));
        participantTrajectoryItem.put("get", operation("Field Deployment & Multimodal", "getParticipantTrajectory",
                "Retrieve recorded trajectory history for a single participant",
                Arrays.asList(
                        pathParam("id", "Participant identifier"),
                        queryParam("limit", "Maximum recent trajectory points to return (default 200)", "integer", false)
                ),
                null,
                responses(
                        "200", jsonResponse("Participant trajectory history", schemaRef("ParticipantTrajectoryResponse")),
                        "404", errorResponse("Participant not found"))));
        paths.put("/api/v1/participants/{id}/trajectory", participantTrajectoryItem);

        paths.put("/api/v1/trajectories", pathItem(
                "get", operation("Field Deployment & Multimodal", "getAllTrajectories",
                        "Retrieve recorded movement trajectories across all participants",
                        Collections.singletonList(
                                queryParam("limitPerParticipant", "Maximum recent points per participant (default 200)", "integer", false)),
                        null,
                        responses("200", jsonResponse("Aggregated participant trajectories", schemaRef("AllTrajectoriesResponse"))))
        ));

        // Task endpoints
        Map<String, Object> tasksItem = new LinkedHashMap<>();
        tasksItem.put("get", operation("Tasks", "listTasks", "List live crowdsensing tasks scoped to the active workspace",
                Arrays.asList(
                        queryParam("workspaceId", "Optional workspace ID filter ('all' or '*' for all workspaces)", "string", false),
                        headerParam("X-CrowdOS-Workspace", "Optional active workspace identifier header", false),
                        headerParam("X-CrowdOS-Api-Key", "Optional scoped developer API key", false)
                ), null,
                responses("200", jsonResponse("Ordered list of tasks", arrayOfRef("LiveTaskView")))));
        tasksItem.put("post", operation("Tasks", "createTask", "Create a new live crowdsensing task (supports Gold Standard & minWorkerTier)",
                Arrays.asList(
                        headerParam("X-CrowdOS-Workspace", "Optional active workspace identifier header", false),
                        headerParam("X-CrowdOS-Api-Key", "Optional scoped developer API key", false)
                ), jsonRequestBody(schemaRef("CreateTaskRequest"), true),
                responses(
                        "201", jsonResponse("Task created", schemaRef("LiveTaskView")),
                        "400", errorResponse("Invalid task creation payload"))));
        paths.put("/api/v1/tasks", tasksItem);

        Map<String, Object> taskByIdItem = new LinkedHashMap<>();
        taskByIdItem.put("get", operation("Tasks", "getTask", "Get a single live task by ID",
                Collections.singletonList(pathParam("taskId", "Task identifier")), null,
                responses(
                        "200", jsonResponse("Task details", schemaRef("LiveTaskView")),
                        "404", errorResponse("Task not found"))));
        taskByIdItem.put("delete", operation("Tasks", "deleteTask", "Delete a live task by ID",
                Collections.singletonList(pathParam("taskId", "Task identifier")), null,
                responses(
                        "200", jsonResponse("Deletion acknowledgement", schemaRef("DeleteTaskResponse")),
                        "404", errorResponse("Task not found"))));
        paths.put("/api/v1/tasks/{taskId}", taskByIdItem);

        paths.put("/api/v1/tasks/dispatch", pathItem(
                "post", operation("Tasks", "dispatchTasks", "Dispatch ready or selected live tasks to participants",
                        null, jsonRequestBody(schemaRef("DispatchRequest"), false),
                        responses(
                                "200", jsonResponse("Dispatch summary and assignment edges", schemaRef("DispatchResponse")),
                                "400", errorResponse("Invalid dispatch request or unknown algorithm"),
                                "409", errorResponse("Dispatch state conflict")))
        ));

        paths.put("/api/v1/tasks/{taskId}/evaluate", pathItem(
                "post", operation("Tasks", "evaluateTask", "Evaluate task submissions with TRO and allocate rewards",
                        Collections.singletonList(pathParam("taskId", "Task identifier")),
                        jsonRequestBody(schemaRef("EvaluateTaskRequest"), false),
                        responses(
                                "200", jsonResponse("Evaluation report and reward allocations", schemaRef("EvaluateTaskResponse")),
                                "400", errorResponse("Invalid evaluation method or parameters"),
                                "404", errorResponse("Task not found"),
                                "409", errorResponse("Task has insufficient submissions to evaluate")))
        ));

        paths.put("/api/v1/tasks/{taskId}/submissions", pathItem(
                "post", operation("Tasks", "submitTaskData", "Submit participant sensing data for a task",
                        Collections.singletonList(pathParam("taskId", "Task identifier")),
                        jsonRequestBody(schemaRef("SubmitDataRequest"), true),
                        responses(
                                "201", jsonResponse("Submission recorded", schemaRef("SubmissionAckResponse")),
                                "400", errorResponse("Invalid submission payload"),
                                "404", errorResponse("Task or participant not found")))
        ));

        paths.put("/api/v1/tasks/open", pathItem(
                "get", operation("Tasks", "listOpenTasks", "List active tasks open for worker self-claim",
                        Collections.singletonList(
                                queryParam("participantId", "Optional worker ID to exclude already assigned tasks", "string", false)),
                        null,
                        responses("200", jsonResponse("Open tasks list", arrayOfRef("LiveTaskView"))))
        ));

        paths.put("/api/v1/tasks/{taskId}/assign-manual", pathItem(
                "post", operation("Tasks", "manualAssignTask", "Manually assign one or more participants to a live task",
                        Collections.singletonList(pathParam("taskId", "Task identifier")),
                        jsonRequestBody(schemaRef("ManualAssignRequest"), true),
                        responses(
                                "200", jsonResponse("Updated task view", schemaRef("LiveTaskView")),
                                "400", errorResponse("Invalid manual assignment request"),
                                "404", errorResponse("Task or participant not found"),
                                "409", errorResponse("Task is already completed or closed")))
        ));

        paths.put("/api/v1/tasks/{taskId}/claim", pathItem(
                "post", operation("Tasks", "claimTask", "Self-claim an open task from the public task hall",
                        Collections.singletonList(pathParam("taskId", "Task identifier")),
                        jsonRequestBody(schemaRef("WorkerClaimRequest"), true),
                        responses(
                                "200", jsonResponse("Claimed task view", schemaRef("LiveTaskView")),
                                "400", errorResponse("Invalid claim request"),
                                "404", errorResponse("Task or participant not found"),
                                "409", errorResponse("Task is closed or not open for claim")))
        ));

        paths.put("/api/v1/tasks/{taskId}/respond", pathItem(
                "post", operation("Tasks", "respondToAssignment", "Accept or decline an assigned task as a worker",
                        Collections.singletonList(pathParam("taskId", "Task identifier")),
                        jsonRequestBody(schemaRef("WorkerRespondRequest"), true),
                        responses(
                                "200", jsonResponse("Updated task view", schemaRef("LiveTaskView")),
                                "400", errorResponse("Invalid worker response action"),
                                "404", errorResponse("Task or participant not found"),
                                "409", errorResponse("Assignment state conflict")))
        ));

        paths.put("/api/v1/tasks/{taskId}/submissions/{submissionId}/review", pathItem(
                "post", operation("Tasks", "reviewSubmission", "Approve or reject an individual task submission",
                        Arrays.asList(
                                pathParam("taskId", "Task identifier"),
                                pathParam("submissionId", "Submission identifier")
                        ),
                        jsonRequestBody(schemaRef("SubmissionReviewRequest"), true),
                        responses(
                                "200", jsonResponse("Persisted submission review audit record", schemaRef("SubmissionReviewRecord")),
                                "400", errorResponse("Invalid review decision"),
                                "404", errorResponse("Task or submission not found")))
        ));

        paths.put("/api/v1/tasks/{taskId}/settle", pathItem(
                "post", operation("Tasks", "settleTask", "Explicitly settle a task and optionally distribute rewards",
                        Collections.singletonList(pathParam("taskId", "Task identifier")),
                        jsonRequestBody(schemaRef("SettleTaskRequest"), false),
                        responses(
                                "200", jsonResponse("Settled task view", schemaRef("LiveTaskView")),
                                "404", errorResponse("Task not found"),
                                "409", errorResponse("Task is already settled or closed")))
        ));

        paths.put("/api/v1/tasks/{taskId}/close", pathItem(
                "post", operation("Tasks", "closeTask", "Manually close a task without forcing reward payout",
                        Collections.singletonList(pathParam("taskId", "Task identifier")),
                        jsonRequestBody(schemaRef("CloseTaskRequest"), false),
                        responses(
                                "200", jsonResponse("Closed task view", schemaRef("LiveTaskView")),
                                "404", errorResponse("Task not found")))
        ));

        // Bulk Import, Form Templates, Deliverables & RBAC Auth (v1.4.0)
        paths.put("/api/v1/tasks/import-csv", pathItem(
                "post", operation("Tasks", "importTasksCsv", "Bulk import WGS84 field tasks from CSV with dry-run preview",
                        null, jsonRequestBody(schemaObj("object"), true),
                        responses("201", jsonResponse("Bulk import summary", schemaObj("object"))))
        ));
        paths.put("/api/v1/tasks/import-geojson", pathItem(
                "post", operation("Tasks", "importTasksGeoJson", "Bulk import WGS84 field tasks from RFC 7946 GeoJSON",
                        null, jsonRequestBody(schemaObj("object"), true),
                        responses("201", jsonResponse("Bulk import summary", schemaObj("object"))))
        ));
        paths.put("/api/v1/tasks/import-template.csv", pathItem(
                "get", operation("Tasks", "downloadCsvImportTemplate", "Download sample UTF-8 BOM CSV task import template",
                        null, null,
                        responses("200", plainTextResponse("Sample CSV template")))
        ));
        paths.put("/api/v1/tasks/import-template.geojson", pathItem(
                "get", operation("Tasks", "downloadGeoJsonImportTemplate", "Download sample RFC 7946 GeoJSON task import template",
                        null, null,
                        responses("200", jsonResponse("Sample GeoJSON template", schemaObj("object"))))
        ));

        Map<String, Object> formTemplatesItem = new LinkedHashMap<>();
        formTemplatesItem.put("get", operation("Form Templates", "listFormTemplates", "List built-in and custom collection form templates",
                null, null,
                responses("200", jsonResponse("Ordered form templates", schemaObj("array")))));
        formTemplatesItem.put("post", operation("Form Templates", "createFormTemplate", "Create a custom field-collection form template",
                null, jsonRequestBody(schemaObj("object"), true),
                responses("201", jsonResponse("Created form template", schemaObj("object")))));
        paths.put("/api/v1/form-templates", formTemplatesItem);

        Map<String, Object> formTemplateByIdItem = new LinkedHashMap<>();
        formTemplateByIdItem.put("get", operation("Form Templates", "getFormTemplate", "Get form template by ID",
                Collections.singletonList(pathParam("templateId", "Form template ID")), null,
                responses("200", jsonResponse("Form template", schemaObj("object")))));
        formTemplateByIdItem.put("put", operation("Form Templates", "updateFormTemplate", "Update a custom form template",
                Collections.singletonList(pathParam("templateId", "Form template ID")),
                jsonRequestBody(schemaObj("object"), true),
                responses("200", jsonResponse("Updated form template", schemaObj("object")))));
        formTemplateByIdItem.put("delete", operation("Form Templates", "deleteFormTemplate", "Delete a custom form template",
                Collections.singletonList(pathParam("templateId", "Form template ID")), null,
                responses("200", jsonResponse("Deletion confirmation", schemaObj("object")))));
        paths.put("/api/v1/form-templates/{templateId}", formTemplateByIdItem);

        paths.put("/api/v1/form-templates/{templateId}/clone", pathItem(
                "post", operation("Form Templates", "cloneFormTemplate", "Clone a built-in or custom template",
                        Collections.singletonList(pathParam("templateId", "Source form template ID")),
                        jsonRequestBody(schemaObj("object"), false),
                        responses("201", jsonResponse("Cloned form template", schemaObj("object"))))
        ));

        paths.put("/api/v1/campaigns/{campaignId}/export/dataset.zip", pathItem(
                "get", operation("Campaigns & History", "exportCampaignDatasetZip",
                        "Download standard dataset ZIP archive (README, original photos, manifest.jsonl, submissions.csv, points.geojson)",
                        Arrays.asList(
                                pathParam("campaignId", "Campaign ID or 'current'"),
                                queryParam("onlyApproved", "Export only APPROVED/AUTO_ACCEPTED rows (default true)", "boolean", false)
                        ),
                        null,
                        responses("200", binaryImageResponse("ZIP archive bytes")))
        ));
        paths.put("/api/v1/campaigns/{campaignId}/export/payout.csv", pathItem(
                "get", operation("Campaigns & History", "exportCampaignPayoutCsv",
                        "Download UTF-8 BOM worker payout and workload CSV sheet",
                        Collections.singletonList(pathParam("campaignId", "Campaign ID or 'current'")),
                        null,
                        responses("200", plainTextResponse("UTF-8 BOM CSV payout sheet")))
        ));

        paths.put("/api/v1/auth/bootstrap", pathItem(
                "post", operation("Auth & RBAC", "bootstrapAdmin", "Create the initial ADMIN account on first boot",
                        null, jsonRequestBody(schemaObj("object"), true),
                        responses("201", jsonResponse("Issued JWT and admin profile", schemaObj("object"))))
        ));
        paths.put("/api/v1/auth/login", pathItem(
                "post", operation("Auth & RBAC", "loginUser", "Authenticate an ADMIN, REVIEWER, or WORKER account",
                        null, jsonRequestBody(schemaObj("object"), true),
                        responses(
                                "200", jsonResponse("Issued JWT and user profile", schemaObj("object")),
                                "429", rateLimitResponse("Authentication rate limit exceeded (AUTH bucket)")))
        ));
        paths.put("/api/v1/auth/register-worker", pathItem(
                "post", operation("Auth & RBAC", "registerWorkerAccount", "Self-register a persistent WORKER account bound to a worker profile",
                        null, jsonRequestBody(schemaObj("object"), true),
                        responses("201", jsonResponse("Issued JWT and bound worker account", schemaObj("object"))))
        ));
        paths.put("/api/v1/auth/me", pathItem(
                "get", operation("Auth & RBAC", "getCurrentUser", "Inspect the authenticated user profile",
                        null, null,
                        responses("200", jsonResponse("Active user view", schemaObj("object"))))
        ));
        Map<String, Object> authUsersItem = new LinkedHashMap<>();
        authUsersItem.put("get", operation("Auth & RBAC", "listUsers", "List user accounts (ADMIN only)",
                null, null,
                responses("200", jsonResponse("User account list", schemaObj("array")))));
        authUsersItem.put("post", operation("Auth & RBAC", "createUser", "Create a new ADMIN, REVIEWER, or WORKER account (ADMIN only)",
                null, jsonRequestBody(schemaObj("object"), true),
                responses("201", jsonResponse("Created user view", schemaObj("object")))));
        paths.put("/api/v1/auth/users", authUsersItem);
        paths.put("/api/v1/auth/users/{userId}", pathItem(
                "patch", operation("Auth & RBAC", "updateUser", "Update user role, displayName, enabled status, or password (ADMIN only)",
                Collections.singletonList(pathParam("userId", "User identifier")),
                jsonRequestBody(schemaObj("object"), true),
                responses("200", jsonResponse("Updated user view", schemaObj("object"))))
        ));

        // VLM Visual Pre-Review, Batch Review & Webhooks (v1.4.0)
        Map<String, Object> aiReviewConfigItem = new LinkedHashMap<>();
        aiReviewConfigItem.put("get", operation("AI Review & Webhooks", "getVlmConfig",
                "Inspect VLM visual pre-review configuration (never exposes API keys)",
                null, null,
                responses("200", jsonResponse("VLM configuration view", schemaObj("object")))));
        aiReviewConfigItem.put("put", operation("AI Review & Webhooks", "updateVlmConfig",
                "Update VLM visual pre-review settings (ADMIN only)",
                null, jsonRequestBody(schemaObj("object"), true),
                responses("200", jsonResponse("Updated VLM configuration", schemaObj("object")))));
        paths.put("/api/v1/ai-review/config", aiReviewConfigItem);

        paths.put("/api/v1/tasks/{taskId}/submissions/{submissionId}/ai-review", pathItem(
                "post", operation("AI Review & Webhooks", "triggerAiPreReview",
                        "Run on-demand VLM visual pre-review (or built-in forensics heuristics) for a submission",
                        Arrays.asList(
                                pathParam("taskId", "Task identifier"),
                                pathParam("submissionId", "Submission identifier")
                        ),
                        null,
                        responses("200", jsonResponse("AI pre-review verdict and score", schemaObj("object"))))
        ));

        paths.put("/api/v1/reviews/batch", pathItem(
                "post", operation("AI Review & Webhooks", "batchReviewSubmissions",
                        "Approve or reject multiple submissions in a single batch call",
                        null, jsonRequestBody(schemaObj("object"), true),
                        responses("200", jsonResponse("Batch review summary", schemaObj("object"))))
        ));

        Map<String, Object> webhooksItem = new LinkedHashMap<>();
        webhooksItem.put("get", operation("AI Review & Webhooks", "listWebhooks",
                "List configured multi-channel webhooks (Generic JSON, Feishu, DingTalk, WeCom)",
                null, null,
                responses("200", jsonResponse("Webhook list", schemaObj("array")))));
        webhooksItem.put("post", operation("AI Review & Webhooks", "createWebhook",
                "Create a new webhook subscription",
                null, jsonRequestBody(schemaObj("object"), true),
                responses("201", jsonResponse("Created webhook", schemaObj("object")))));
        paths.put("/api/v1/webhooks", webhooksItem);

        Map<String, Object> webhookByIdItem = new LinkedHashMap<>();
        webhookByIdItem.put("put", operation("AI Review & Webhooks", "updateWebhook",
                "Update an existing webhook configuration",
                Collections.singletonList(pathParam("webhookId", "Webhook identifier")),
                jsonRequestBody(schemaObj("object"), true),
                responses("200", jsonResponse("Updated webhook", schemaObj("object")))));
        webhookByIdItem.put("delete", operation("AI Review & Webhooks", "deleteWebhook",
                "Delete a webhook subscription",
                Collections.singletonList(pathParam("webhookId", "Webhook identifier")),
                null,
                responses("200", jsonResponse("Deletion confirmation", schemaObj("object")))));
        paths.put("/api/v1/webhooks/{webhookId}", webhookByIdItem);

        paths.put("/api/v1/webhooks/{webhookId}/test", pathItem(
                "post", operation("AI Review & Webhooks", "testWebhook",
                        "Send a synchronous test delivery to a webhook and return the result",
                        Collections.singletonList(pathParam("webhookId", "Webhook identifier")),
                        null,
                        responses("200", jsonResponse("Webhook delivery log", schemaObj("object"))))
        ));

        paths.put("/api/v1/webhooks/deliveries", pathItem(
                "get", operation("AI Review & Webhooks", "listWebhookDeliveries",
                        "List recent webhook delivery audit logs",
                        Arrays.asList(
                                queryParam("webhookId", "Optional webhook ID filter", "string", false),
                                queryParam("limit", "Maximum rows (1-200)", "integer", false)
                        ),
                        null,
                        responses("200", jsonResponse("Webhook deliveries", schemaObj("array"))))
        ));

        // Campaigns, Permanent Worker Profiles & Experiment History (Milestone 9)
        paths.put("/api/v1/campaigns", pathItem(
                "get", operation("Campaigns & History", "listCampaigns", "List all active and archived field collection campaigns",
                        null, null,
                        responses("200", jsonResponse("Ordered campaign summaries", arrayOfRef("CampaignSummary"))))
        ));

        paths.put("/api/v1/campaigns/{campaignId}", pathItem(
                "get", operation("Campaigns & History", "getCampaign", "Retrieve full details and archived snapshot for a campaign",
                        Collections.singletonList(pathParam("campaignId", "Campaign identifier")), null,
                        responses(
                                "200", jsonResponse("Campaign detail with snapshot, media, reviews, and experiments", schemaRef("CampaignDetail")),
                                "404", errorResponse("Campaign not found")))
        ));

        paths.put("/api/v1/campaigns/archive-and-new", pathItem(
                "post", operation("Campaigns & History", "archiveAndStartNewCampaign",
                        "Archive current active campaign and open a fresh campaign while optionally keeping human workers",
                        null, jsonRequestBody(schemaRef("ArchiveCampaignRequest"), false),
                        responses("200", jsonResponse("Archived campaign, new active campaign, and fresh snapshot", schemaRef("ArchiveCampaignResponse"))))
        ));

        paths.put("/api/v1/worker-profiles", pathItem(
                "get", operation("Campaigns & History", "listWorkerProfiles",
                        "List persistent cross-campaign human worker profiles",
                        null, null,
                        responses("200", jsonResponse("Ordered worker profiles", arrayOfRef("WorkerProfileResponse"))))
        ));

        paths.put("/api/v1/experiments/history", pathItem(
                "get", operation("Campaigns & History", "listExperimentRuns",
                        "List permanent research experiment run records with optional filters",
                        Arrays.asList(
                                queryParam("campaignId", "Optional campaign identifier filter", "string", false),
                                queryParam("kind", "Optional experiment kind filter", "string", false),
                                queryParam("limit", "Maximum records to return (default 100)", "integer", false)
                        ),
                        null,
                        responses("200", jsonResponse("Ordered experiment run records", arrayOfRef("ExperimentRunRecord"))))
        ));

        // Participant & Sensor endpoints
        Map<String, Object> participantsItem = new LinkedHashMap<>();
        participantsItem.put("get", operation("Participants & Sensors", "listParticipants",
                "List all registered human and virtual participants",
                null, null,
                responses("200", jsonResponse("Ordered list of participants", arrayOfRef("LiveParticipantView")))));
        participantsItem.put("post", operation("Participants & Sensors", "registerParticipant",
                "Register a new human or virtual participant",
                null, jsonRequestBody(schemaRef("RegisterParticipantRequest"), true),
                responses(
                        "201", jsonResponse("Participant registered", schemaRef("LiveParticipantView")),
                        "400", errorResponse("Invalid participant payload"),
                        "409", errorResponse("Participant already exists"))));
        paths.put("/api/v1/participants", participantsItem);

        Map<String, Object> participantByIdItem = new LinkedHashMap<>();
        participantByIdItem.put("get", operation("Participants & Sensors", "getParticipant",
                "Get a single participant by ID",
                Collections.singletonList(pathParam("id", "Participant identifier")), null,
                responses(
                        "200", jsonResponse("Participant details", schemaRef("LiveParticipantView")),
                        "404", errorResponse("Participant not found"))));
        participantByIdItem.put("put", operation("Participants & Sensors", "updateParticipant",
                "Partially update mutable participant attributes",
                Collections.singletonList(pathParam("id", "Participant identifier")),
                jsonRequestBody(schemaRef("UpdateParticipantRequest"), true),
                responses(
                        "200", jsonResponse("Updated participant", schemaRef("LiveParticipantView")),
                        "400", errorResponse("Invalid update payload"),
                        "404", errorResponse("Participant not found"))));
        paths.put("/api/v1/participants/{id}", participantByIdItem);

        paths.put("/api/v1/participants/{id}/assignments", pathItem(
                "get", operation("Participants & Sensors", "getWorkerAssignments",
                        "Get assigned tasks and recent submissions for a worker",
                        Collections.singletonList(pathParam("id", "Participant identifier")), null,
                        responses(
                                "200", jsonResponse("Worker assignments and submissions", schemaRef("WorkerAssignmentsResponse")),
                                "404", errorResponse("Participant not found")))
        ));

        paths.put("/api/v1/participants/{id}/recharge", pathItem(
                "post", operation("Participants & Sensors", "rechargeParticipant",
                        "Recharge a heterogeneous participant's battery level to the target percentage",
                        Collections.singletonList(pathParam("id", "Participant identifier")),
                        jsonRequestBody(schemaRef("RechargeParticipantRequest"), false),
                        responses(
                                "200", jsonResponse("Recharged participant view", schemaRef("LiveParticipantView")),
                                "400", errorResponse("Invalid targetBattery value"),
                                "404", errorResponse("Participant not found")))
        ));

        paths.put("/api/v1/sensors/ingest", pathItem(
                "post", operation("Participants & Sensors", "ingestSensor",
                        "Ingest a raw sensor sample through SensorPipelineService",
                        null, jsonRequestBody(schemaRef("SensorIngestRequest"), true),
                        responses(
                                "200", jsonResponse("Sensor ingest result", schemaRef("SensorIngestResult")),
                                "400", errorResponse("Invalid sensor payload")))
        ));

        paths.put("/api/v1/sensors/{deviceId}/summary", pathItem(
                "get", operation("Participants & Sensors", "getSensorSummary",
                        "Get time-window aggregate statistics for a device sensor stream",
                        Arrays.asList(
                                pathParam("deviceId", "Device identifier"),
                                queryParam("sensorType", "Sensor type identifier", "string", true),
                                queryParam("from", "Inclusive window start timestamp (epoch millis)", "integer", false),
                                queryParam("to", "Inclusive window end timestamp (epoch millis)", "integer", false)
                        ),
                        null,
                        responses(
                                "200", jsonResponse("Aggregated sensor summary", schemaRef("SensorSummary")),
                                "400", errorResponse("Missing or invalid query parameters")))
        ));

        // Algorithm endpoints (ALGO AaaS + crowdos-server active algorithm)
        paths.put("/api/v1/algorithms", pathItem(
                "get", operation("Algorithms", "listAlgorithms",
                        "List all registered built-in and SPI algorithms with @PaperReference metadata (ALGO AaaS)",
                        Collections.singletonList(
                                queryParam("papersOnly", "Return only paper-backed algorithms", "boolean", false)),
                        null,
                        responses("200", jsonResponse("Algorithm catalog response", objectSchema())))
        ));

        Map<String, Object> activeAlgoItem = new LinkedHashMap<>();
        activeAlgoItem.put("get", operation("Algorithms", "getActiveAlgorithm",
                "Get the currently active CrowdKernel scheduling algorithm",
                null, null,
                responses("200", jsonResponse("Active algorithm and metadata", schemaRef("ActiveAlgorithmResponse")))));
        activeAlgoItem.put("put", operation("Algorithms", "setActiveAlgorithm",
                "Switch the active CrowdKernel scheduling algorithm",
                null, jsonRequestBody(schemaRef("ActiveAlgorithmRequest"), true),
                responses(
                        "200", jsonResponse("Updated active algorithm", schemaRef("ActiveAlgorithmResponse")),
                        "400", errorResponse("Unknown or blank algorithm name"))));
        paths.put("/api/v1/algorithms/active", activeAlgoItem);

        paths.put("/api/v1/assign", pathItem(
                "post", operation("Algorithms", "statelessAssign",
                        "Run stateless multi-constraint task assignment via ALGO AaaS",
                        null, jsonRequestBody(objectSchema(), true),
                        responses(
                                "200", jsonResponse("Stateless assignment result", objectSchema()),
                                "400", errorResponse("Invalid assignment payload or unknown algorithm")))
        ));

        paths.put("/api/v1/auction/settle", pathItem(
                "post", operation("Algorithms", "settleAuction",
                        "Run PrivacyTruthfulAuction winner selection and Myerson critical payment settlement (ALGO AaaS)",
                        null, jsonRequestBody(objectSchema(), true),
                        responses(
                                "200", jsonResponse("Auction settlement result", objectSchema()),
                                "400", errorResponse("Invalid auction payload")))
        ));

        paths.put("/api/v1/auction/stackelberg", pathItem(
                "post", operation("Algorithms", "settleStackelbergAuction",
                        "Run stateless Stackelberg posted-price or online dynamic-budget settlement with optional IR/IC audit (ALGO AaaS)",
                        null, jsonRequestBody(objectSchema(), true),
                        responses(
                                "200", jsonResponse("Stackelberg settlement and optional audit result", objectSchema()),
                                "400", errorResponse("Invalid Stackelberg settlement payload")))
        ));

        // Geo-DP Privacy & Game-Theoretic Incentive endpoints
        Map<String, Object> privacyConfigItem = new LinkedHashMap<>();
        privacyConfigItem.put("get", operation("Privacy & Incentives", "getPrivacyConfig",
                "Get current Geo-Indistinguishability (Geo-DP) location privacy configuration and participant overlays",
                null, null,
                responses("200", jsonResponse("Geo-DP privacy configuration and overlays", schemaRef("PrivacyConfigResponse")))));
        privacyConfigItem.put("put", operation("Privacy & Incentives", "updatePrivacyConfig",
                "Update Geo-DP location privacy toggle, epsilon, and deterministic seed",
                null, jsonRequestBody(schemaRef("PrivacyConfigRequest"), false),
                responses(
                        "200", jsonResponse("Updated Geo-DP privacy configuration and overlays", schemaRef("PrivacyConfigResponse")),
                        "400", errorResponse("Invalid epsilon or privacy parameters"))));
        paths.put("/api/v1/privacy/config", privacyConfigItem);

        paths.put("/api/v1/privacy/tradeoff", pathItem(
                "post", operation("Privacy & Incentives", "evaluatePrivacyTradeoff",
                        "Evaluate Geo-DP privacy-utility tradeoff curve across epsilon values and render SVG chart",
                        null, jsonRequestBody(schemaRef("PrivacyTradeoffRequest"), false),
                        responses(
                                "200", jsonResponse("Privacy-utility tradeoff points and SVG chart", schemaRef("PrivacyTradeoffResponse")),
                                "400", errorResponse("Invalid epsilons, algorithm, or preset")))
        ));

        paths.put("/api/v1/incentives/evaluate", pathItem(
                "post", operation("Privacy & Incentives", "evaluateIncentives",
                        "Audit StackelbergIncentive, PrivacyTruthfulAuction, and FirstPriceBaseline for IR and DSIC truthfulness",
                        null, jsonRequestBody(schemaRef("IncentiveEvaluateRequest"), false),
                        responses(
                                "200", jsonResponse("Incentive mechanism comparison summaries and SVG chart", schemaRef("IncentiveEvaluateResponse")),
                                "400", errorResponse("Invalid budget or bidder parameters"),
                                "404", errorResponse("Referenced task not found")))
        ));

        // Hybrid simulation endpoints
        paths.put("/api/v1/hybrid/preset", pathItem(
                "post", operation("Hybrid Simulation", "loadHybridPreset",
                        "Load a synthetic scenario preset into the live hybrid crowd canvas",
                        null, jsonRequestBody(schemaRef("HybridPresetRequest"), false),
                        responses(
                                "200", jsonResponse("Updated system snapshot", schemaRef("SystemSnapshotResponse")),
                                "400", errorResponse("Invalid preset name or parameters")))
        ));

        paths.put("/api/v1/hybrid/spawn", pathItem(
                "post", operation("Hybrid Simulation", "spawnVirtualWorkers",
                        "Spawn additional virtual workers with configurable reliability and malicious ratios",
                        null, jsonRequestBody(schemaRef("HybridSpawnRequest"), false),
                        responses(
                                "200", jsonResponse("Newly spawned virtual workers", arrayOfRef("LiveParticipantView")),
                                "400", errorResponse("Invalid spawn parameters")))
        ));

        paths.put("/api/v1/hybrid/step", pathItem(
                "post", operation("Hybrid Simulation", "stepHybridSimulation",
                        "Advance the hybrid human/virtual crowd simulation by one discrete step",
                        null, jsonRequestBody(schemaRef("HybridStepRequest"), false),
                        responses(
                                "200", jsonResponse("Step metrics and updated snapshot", schemaRef("HybridStepResponse")),
                                "400", errorResponse("Invalid step parameters")))
        ));

        paths.put("/api/v1/hybrid/reset", pathItem(
                "post", operation("Hybrid Simulation", "resetHybridSimulation",
                        "Reset hybrid step counter and clear live crowd state",
                        null, null,
                        responses("200", jsonResponse("Fresh empty system snapshot", schemaRef("SystemSnapshotResponse"))))
        ));

        // Benchmark & Agent endpoints
        paths.put("/api/v1/benchmark/run", pathItem(
                "post", operation("Benchmark & Agent", "runBenchmark",
                        "Run a single- or multi-seed multi-algorithm benchmark against a preset, dataset sample, or live canvas with LaTeX/BibTeX/SVG exports",
                        null, jsonRequestBody(schemaRef("BenchmarkRunRequest"), false),
                        responses(
                                "200", jsonResponse("Benchmark metrics with Markdown, CSV, LaTeX, BibTeX, and SVG exports", schemaRef("BenchmarkRunResponse")),
                                "400", errorResponse("Invalid benchmark configuration")))
        ));

        // Real-World Datasets & Parameter Sweep Experiments
        paths.put("/api/v1/datasets", pathItem(
                "get", operation("Datasets & Experiments", "listDatasets",
                        "List built-in anonymized real-world dataset samples",
                        null, null,
                        responses("200", jsonResponse("Built-in dataset summaries", arrayOfRef("DatasetSummary"))))
        ));

        paths.put("/api/v1/datasets/import", pathItem(
                "post", operation("Datasets & Experiments", "importDataset",
                        "Import a built-in real-world dataset sample or parse raw GeoLife/Foursquare/Taxi text, optionally loading to the live canvas",
                        null, jsonRequestBody(schemaRef("DatasetImportRequest"), true),
                        responses(
                                "200", jsonResponse("Imported scenario and optional live canvas snapshot", schemaRef("DatasetImportResponse")),
                                "400", errorResponse("Invalid dataset import payload or format")))
        ));

        paths.put("/api/v1/experiments/sweep", pathItem(
                "post", operation("Datasets & Experiments", "runParameterSweep",
                        "Execute a multi-seed 1D parameter sensitivity sweep with publication-grade Markdown, CSV, LaTeX, BibTeX, and SVG exports",
                        null, jsonRequestBody(schemaRef("ParameterSweepRequest"), true),
                        responses(
                                "200", jsonResponse("Parameter sweep report and multi-format publication exports", schemaRef("ParameterSweepResponse")),
                                "400", errorResponse("Invalid parameter sweep configuration")))
        ));

        paths.put("/api/v1/agent/status", pathItem(
                "get", operation("Benchmark & Agent", "getAgentStatus",
                        "Get non-secret CrowdBot / MeCo runtime configuration status",
                        null, null,
                        responses("200", jsonResponse("Agent status response", schemaRef("AgentStatusResponse"))))
        ));

        paths.put("/api/v1/agent/reset", pathItem(
                "post", operation("Benchmark & Agent", "resetAgentSession",
                        "Reset CrowdBot session and clear MeCo task memoization cache",
                        null, jsonRequestBody(objectSchema(), false),
                        responses("200", jsonResponse("Updated agent status after reset", schemaRef("AgentStatusResponse"))))
        ));

        paths.put("/api/v1/agent/chat", pathItem(
                "post", operation("Benchmark & Agent", "chatWithAgent",
                        "Send a prompt to the embedded CrowdOS AI assistant with multi-step live tool calling and MeCo memoization",
                        null, jsonRequestBody(schemaRef("AgentChatRequest"), true),
                        responses(
                                "200", jsonResponse("Assistant reply, live tool steps, and optional action result", schemaRef("AgentChatResponse")),
                                "400", errorResponse("Invalid chat request")))
        ));

        paths.put("/api/v1/agent/analyze-experiment", pathItem(
                "post", operation("Benchmark & Agent", "analyzeExperiment",
                        "Draft statistically grounded CN/EN paper conclusions, LaTeX discussion snippets, and verified @PaperReference citations",
                        null, jsonRequestBody(schemaRef("ExperimentAnalysisRequest"), false),
                        responses(
                                "200", jsonResponse("Grounded experiment analysis, LaTeX snippet, Markdown report, and verified citations", schemaRef("ExperimentAnalysisResponse")),
                                "400", errorResponse("Invalid sourceType or missing experiment payload")))
        ));

        // v1.5.0 Paper OS: TRAF Complex Task Resolution & Periodic Schedules
        paths.put("/api/v1/tasks/decompose/polygon", pathItem(
                "post", operation("Paper OS (v1.5.0)", "decomposePolygon",
                        "Decompose a WGS84 polygon region into a grid of spatial child tasks using Kernel SpatioPolygon",
                        null, jsonRequestBody(schemaObj("object"), true),
                        responses(
                                "201", jsonResponse("Created task group and child tasks", schemaObj("object")),
                                "400", errorResponse("Invalid polygon geometry")))
        ));
        paths.put("/api/v1/tasks/decompose/polyline", pathItem(
                "post", operation("Paper OS (v1.5.0)", "decomposePolyline",
                        "Decompose a WGS84 polyline route into evenly spaced spatial child tasks along Haversine segments",
                        null, jsonRequestBody(schemaObj("object"), true),
                        responses(
                                "201", jsonResponse("Created route task group and child tasks", schemaObj("object")),
                                "400", errorResponse("Invalid polyline waypoints")))
        ));
        paths.put("/api/v1/task-groups", pathItem(
                "get", operation("Paper OS (v1.5.0)", "listTaskGroups",
                        "List polygon/polyline/scheduled task groups with live coverage metrics",
                        Collections.singletonList(queryParam("campaignId", "Optional campaign ID filter", "string", false)),
                        null,
                        responses("200", jsonResponse("Task group list", schemaObj("array"))))
        ));
        Map<String, Object> taskGroupByIdItem = new LinkedHashMap<>();
        taskGroupByIdItem.put("get", operation("Paper OS (v1.5.0)", "getTaskGroup",
                "Get a single task group with live completion coverage",
                Collections.singletonList(pathParam("groupId", "Task group identifier")), null,
                responses("200", jsonResponse("Task group details", schemaObj("object")), "404", errorResponse("Task group not found"))));
        taskGroupByIdItem.put("delete", operation("Paper OS (v1.5.0)", "deleteTaskGroup",
                "Delete a task group record",
                Collections.singletonList(pathParam("groupId", "Task group identifier")), null,
                responses("200", jsonResponse("Deletion confirmation", schemaObj("object")), "404", errorResponse("Task group not found"))));
        paths.put("/api/v1/task-groups/{groupId}", taskGroupByIdItem);

        Map<String, Object> schedulesItem = new LinkedHashMap<>();
        schedulesItem.put("get", operation("Paper OS (v1.5.0)", "listSchedules",
                "List periodic patrol task schedules",
                Collections.singletonList(queryParam("campaignId", "Optional campaign ID filter", "string", false)),
                null,
                responses("200", jsonResponse("Schedule list", schemaObj("array")))));
        schedulesItem.put("post", operation("Paper OS (v1.5.0)", "createSchedule",
                "Create a periodic patrol task schedule",
                null, jsonRequestBody(schemaObj("object"), true),
                responses("201", jsonResponse("Created task schedule", schemaObj("object")), "400", errorResponse("Invalid schedule configuration"))));
        paths.put("/api/v1/schedules", schedulesItem);

        Map<String, Object> scheduleByIdItem = new LinkedHashMap<>();
        scheduleByIdItem.put("patch", operation("Paper OS (v1.5.0)", "updateSchedule",
                "Update a periodic patrol schedule",
                Collections.singletonList(pathParam("scheduleId", "Schedule identifier")),
                jsonRequestBody(schemaObj("object"), true),
                responses("200", jsonResponse("Updated task schedule", schemaObj("object")), "404", errorResponse("Schedule not found"))));
        scheduleByIdItem.put("delete", operation("Paper OS (v1.5.0)", "deleteSchedule",
                "Delete a periodic patrol schedule",
                Collections.singletonList(pathParam("scheduleId", "Schedule identifier")), null,
                responses("200", jsonResponse("Deletion confirmation", schemaObj("object")), "404", errorResponse("Schedule not found"))));
        paths.put("/api/v1/schedules/{scheduleId}", scheduleByIdItem);

        paths.put("/api/v1/schedules/{scheduleId}/trigger", pathItem(
                "post", operation("Paper OS (v1.5.0)", "triggerSchedule",
                        "Manually trigger a periodic patrol schedule to generate a fresh task batch",
                        Collections.singletonList(pathParam("scheduleId", "Schedule identifier")), null,
                        responses("201", jsonResponse("Generated task batch and group", schemaObj("object")), "404", errorResponse("Schedule not found")))
        ));

        // v1.5.0 Paper OS: IRM Cross-Task Data Reuse & Opportunistic Task Bundling
        paths.put("/api/v1/tasks/{taskId}/reusable-data", pathItem(
                "get", operation("Paper OS (v1.5.0)", "findReusableData",
                        "Find nearby recent verified submissions from other tasks eligible for cross-task data reuse",
                        Arrays.asList(
                                pathParam("taskId", "Target task identifier"),
                                queryParam("maxDistanceMeters", "Maximum spatial radius in meters (default 200)", "number", false),
                                queryParam("maxAgeMinutes", "Maximum submission age in minutes (default 180)", "number", false)
                        ),
                        null,
                        responses("200", jsonResponse("Ranked reusable data candidates", schemaObj("array")), "404", errorResponse("Task not found")))
        ));
        paths.put("/api/v1/tasks/{taskId}/reuse-data", pathItem(
                "post", operation("Paper OS (v1.5.0)", "reuseTaskData",
                        "Apply a verified submission from another task onto the target task via IRM data reuse",
                        Collections.singletonList(pathParam("taskId", "Target task identifier")),
                        jsonRequestBody(schemaObj("object"), true),
                        responses("200", jsonResponse("Reused submission acknowledgement", schemaRef("SubmissionAckResponse")), "404", errorResponse("Task or submission not found")))
        ));
        paths.put("/api/v1/bundles", pathItem(
                "get", operation("Paper OS (v1.5.0)", "listBundles",
                        "List spatial task bundles with refreshed stop statuses",
                        Arrays.asList(
                                queryParam("status", "Optional bundle status filter (OPEN/CLAIMED/COMPLETED)", "string", false),
                                queryParam("campaignId", "Optional campaign ID filter", "string", false)
                        ),
                        null,
                        responses("200", jsonResponse("Task bundle list", schemaObj("array"))))
        ));
        paths.put("/api/v1/bundles/auto", pathItem(
                "post", operation("Paper OS (v1.5.0)", "autoGenerateBundles",
                        "Automatically cluster open unbundled GEO tasks into TSP-ordered opportunistic route bundles",
                        null, jsonRequestBody(schemaObj("object"), false),
                        responses("201", jsonResponse("Generated task bundles", schemaObj("array"))))
        ));
        Map<String, Object> bundleByIdItem = new LinkedHashMap<>();
        bundleByIdItem.put("get", operation("Paper OS (v1.5.0)", "getBundle",
                "Get a single spatial task bundle with live stop statuses",
                Collections.singletonList(pathParam("bundleId", "Bundle identifier")), null,
                responses("200", jsonResponse("Task bundle details", schemaObj("object")), "404", errorResponse("Bundle not found"))));
        bundleByIdItem.put("delete", operation("Paper OS (v1.5.0)", "deleteBundle",
                "Delete a task bundle and release its child tasks' bundle tags",
                Collections.singletonList(pathParam("bundleId", "Bundle identifier")), null,
                responses("200", jsonResponse("Deletion confirmation", schemaObj("object")), "404", errorResponse("Bundle not found"))));
        paths.put("/api/v1/bundles/{bundleId}", bundleByIdItem);

        paths.put("/api/v1/bundles/{bundleId}/claim", pathItem(
                "post", operation("Paper OS (v1.5.0)", "claimBundle",
                        "Atomically claim all open child tasks in a spatial task bundle for a participant",
                        Collections.singletonList(pathParam("bundleId", "Bundle identifier")),
                        jsonRequestBody(schemaObj("object"), true),
                        responses("200", jsonResponse("Claimed task bundle", schemaObj("object")), "404", errorResponse("Bundle or participant not found"), "409", errorResponse("Bundle already claimed")))
        ));

        // v1.5.0 Paper OS: Kernel InterruptManager SLA Watchdog & Reassignment
        paths.put("/api/v1/tasks/{taskId}/interrupt", pathItem(
                "post", operation("Paper OS (v1.5.0)", "interruptTask",
                        "Interrupt an active task via Kernel InterruptManager, release assignees, and optionally requeue/auto-redispatch",
                        Collections.singletonList(pathParam("taskId", "Task identifier")),
                        jsonRequestBody(schemaObj("object"), false),
                        responses("200", jsonResponse("Interrupt and reassignment result", schemaObj("object")), "404", errorResponse("Task not found"), "409", errorResponse("Task already completed or closed")))
        ));
        paths.put("/api/v1/tasks/sla-sweep", pathItem(
                "post", operation("Paper OS (v1.5.0)", "runSlaSweep",
                        "Sweep IN_PROGRESS tasks for SLA timeouts, offline workers, or critically low battery and auto-reassign via Kernel InterruptManager",
                        null, null,
                        responses("200", jsonResponse("SLA sweep summary and interrupt events", schemaObj("object"))))
        ));

        // v1.5.0 Paper OS: TRO Spatial IDW Heatmap Interpolation
        paths.put("/api/v1/analytics/heatmap", pathItem(
                "get", operation("Paper OS (v1.5.0)", "getSpatialHeatmap",
                        "Compute an Inverse Distance Weighting (IDW) spatial heatmap grid across verified WGS84 submissions",
                        Arrays.asList(
                                queryParam("metric", "Numeric metric name (default 'numeric', or key in sensorReadings/formAnswers)", "string", false),
                                queryParam("gridSize", "Grid resolution per axis (4..24, default 12)", "integer", false),
                                queryParam("power", "IDW distance decay exponent (0.5..6.0, default 2.0)", "number", false),
                                queryParam("campaignId", "Optional campaign ID filter", "string", false)
                        ),
                        null,
                        responses("200", jsonResponse("Interpolated IDW spatial heatmap grid and raw samples", schemaObj("object"))))
        ));

        // v1.6.0 Open Ecosystem: Multi-Tenant Workspaces & Scoped Developer API Keys
        Map<String, Object> workspacesItem = new LinkedHashMap<>();
        workspacesItem.put("get", operation("Open Ecosystem (v1.6.0)", "listWorkspaces",
                "List all project workspaces (automatically ensures ws-default exists)",
                null, null,
                responses("200", jsonResponse("Workspace list", arrayOfRef("WorkspaceRecord")))));
        workspacesItem.put("post", operation("Open Ecosystem (v1.6.0)", "createWorkspace",
                "Create a new isolated project workspace with unique slug",
                null, jsonRequestBody(schemaRef("CreateWorkspaceRequest"), true),
                responses(
                        "201", jsonResponse("Created workspace record", schemaRef("WorkspaceRecord")),
                        "400", errorResponse("Invalid or duplicate workspace slug"))));
        paths.put("/api/v1/workspaces", workspacesItem);

        Map<String, Object> workspaceByIdItem = new LinkedHashMap<>();
        workspaceByIdItem.put("put", operation("Open Ecosystem (v1.6.0)", "updateWorkspace",
                "Update a workspace's name, description, or slug",
                Collections.singletonList(pathParam("id", "Workspace identifier")),
                jsonRequestBody(schemaRef("CreateWorkspaceRequest"), true),
                responses(
                        "200", jsonResponse("Updated workspace record", schemaRef("WorkspaceRecord")),
                        "400", errorResponse("Invalid or duplicate workspace slug"),
                        "404", errorResponse("Workspace not found"))));
        workspaceByIdItem.put("delete", operation("Open Ecosystem (v1.6.0)", "deleteWorkspace",
                "Delete a non-default workspace and revoke its API keys (ws-default cannot be deleted)",
                Collections.singletonList(pathParam("id", "Workspace identifier")), null,
                responses(
                        "200", jsonResponse("Deletion confirmation", schemaObj("object")),
                        "400", errorResponse("Cannot delete default workspace ws-default"),
                        "404", errorResponse("Workspace not found"))));
        paths.put("/api/v1/workspaces/{id}", workspaceByIdItem);

        Map<String, Object> apiKeysItem = new LinkedHashMap<>();
        apiKeysItem.put("get", operation("Open Ecosystem (v1.6.0)", "listApiKeys",
                "List scoped developer API keys (never exposes keyHash)",
                Collections.singletonList(queryParam("workspaceId", "Optional workspace ID filter", "string", false)),
                null,
                responses("200", jsonResponse("API key views", arrayOfRef("AppApiKeyView")))));
        apiKeysItem.put("post", operation("Open Ecosystem (v1.6.0)", "createApiKey",
                "Issue a scoped developer API key (crdos_live_*) returning the plaintext key exactly once",
                null, jsonRequestBody(schemaRef("CreateApiKeyRequest"), true),
                responses(
                        "201", jsonResponse("Issued API key view and one-time plaintextKey", schemaRef("CreateApiKeyResponse")),
                        "400", errorResponse("Invalid API key request"),
                        "404", errorResponse("Workspace not found"))));
        paths.put("/api/v1/api-keys", apiKeysItem);

        Map<String, Object> apiKeyByIdItem = new LinkedHashMap<>();
        apiKeyByIdItem.put("patch", operation("Open Ecosystem (v1.6.0)", "toggleApiKeyPatch",
                "Enable or disable an existing developer API key",
                Collections.singletonList(pathParam("id", "API key identifier")),
                jsonRequestBody(schemaObj("object"), true),
                responses(
                        "200", jsonResponse("Updated API key view", schemaRef("AppApiKeyView")),
                        "404", errorResponse("API key not found"))));
        apiKeyByIdItem.put("delete", operation("Open Ecosystem (v1.6.0)", "deleteApiKey",
                "Permanently delete a developer API key",
                Collections.singletonList(pathParam("id", "API key identifier")), null,
                responses(
                        "200", jsonResponse("Deletion confirmation", schemaObj("object")),
                        "404", errorResponse("API key not found"))));
        paths.put("/api/v1/api-keys/{id}", apiKeyByIdItem);

        paths.put("/api/v1/api-keys/{id}/toggle", pathItem(
                "put", operation("Open Ecosystem (v1.6.0)", "toggleApiKey",
                        "Enable or disable an existing developer API key via PUT /toggle",
                        Collections.singletonList(pathParam("id", "API key identifier")),
                        jsonRequestBody(schemaObj("object"), true),
                        responses(
                                "200", jsonResponse("Updated API key view", schemaRef("AppApiKeyView")),
                                "404", errorResponse("API key not found")))
        ));

        // v1.7.0 Production Operations: Spring Boot Actuator Health & Prometheus Metrics
        paths.put("/actuator/health", pathItem(
                "get", operation("Production Operations (v1.7.0)", "getActuatorHealth",
                        "Spring Boot Actuator liveness/readiness health probe (always bypasses API rate limiting)",
                        null, null,
                        responses(
                                "200", jsonResponse("Actuator health status (UP)", schemaRef("ActuatorHealthResponse")),
                                "503", jsonResponse("Actuator health status (DOWN)", schemaRef("ActuatorHealthResponse"))))
        ));

        paths.put("/actuator/prometheus", pathItem(
                "get", operation("Production Operations (v1.7.0)", "scrapePrometheusMetrics",
                        "Prometheus text exposition metrics including crowdos_tasks_total, crowdos_tasks_active, "
                                + "crowdos_participants_total, crowdos_participants_human, crowdos_submissions_total, "
                                + "crowdos_uptime_seconds, crowdos_rate_limited_total, HTTP latency, and JVM heap metrics",
                        null, null,
                        responses(
                                "200", plainTextResponse("Prometheus exposition format metrics scrape")))
        ));

        return paths;
    }

    private static Map<String, Object> buildComponents() {
        Map<String, Object> schemas = new LinkedHashMap<>();
        schemas.put("ErrorResponse", objectWithProps(
                prop("timestamp", "integer"),
                prop("status", "integer"),
                prop("error", "string"),
                prop("message", "string")
        ));
        schemas.put("DeleteTaskResponse", objectWithProps(
                prop("taskId", "string"),
                prop("deleted", "boolean")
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
                prop("queryParamName", "string")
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
        parameters.put("WorkspaceHeader", headerParam("X-CrowdOS-Workspace", "Target project workspace ID (defaults to ws-default)", false));
        parameters.put("ApiKeyHeader", headerParam("X-CrowdOS-Api-Key", "Scoped developer API key (crdos_live_*)", false));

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

    private static Map<String, Object> pathItem(String method, Map<String, Object> op) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put(method, op);
        return item;
    }

    private static Map<String, Object> operation(
            String tag,
            String operationId,
            String summary,
            List<Map<String, Object>> parameters,
            Map<String, Object> requestBody,
            Map<String, Object> responses) {
        Map<String, Object> op = new LinkedHashMap<>();
        op.put("tags", Collections.singletonList(tag));
        op.put("operationId", operationId);
        op.put("summary", summary);
        if (parameters != null && !parameters.isEmpty()) {
            op.put("parameters", parameters);
        }
        if (requestBody != null) {
            op.put("requestBody", requestBody);
        }
        op.put("responses", responses);
        return op;
    }

    private static Map<String, Object> pathParam(String name, String description) {
        Map<String, Object> param = new LinkedHashMap<>();
        param.put("name", name);
        param.put("in", "path");
        param.put("required", Boolean.TRUE);
        param.put("description", description);
        param.put("schema", simpleType("string"));
        return param;
    }

    private static Map<String, Object> queryParam(String name, String description, String type, boolean required) {
        Map<String, Object> param = new LinkedHashMap<>();
        param.put("name", name);
        param.put("in", "query");
        param.put("required", Boolean.valueOf(required));
        param.put("description", description);
        param.put("schema", simpleType(type));
        return param;
    }

    private static Map<String, Object> headerParam(String name, String description, boolean required) {
        Map<String, Object> param = new LinkedHashMap<>();
        param.put("name", name);
        param.put("in", "header");
        param.put("required", Boolean.valueOf(required));
        param.put("description", description);
        param.put("schema", simpleType("string"));
        return param;
    }

    private static Map<String, Object> jsonRequestBody(Map<String, Object> schema, boolean required) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("required", Boolean.valueOf(required));
        Map<String, Object> media = new LinkedHashMap<>();
        media.put("schema", schema);
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("application/json", media);
        body.put("content", content);
        return body;
    }

    private static Map<String, Object> responses(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }

    private static Map<String, Object> jsonResponse(String description, Map<String, Object> schema) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("description", description);
        Map<String, Object> media = new LinkedHashMap<>();
        media.put("schema", schema);
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("application/json", media);
        resp.put("content", content);
        return resp;
    }

    private static Map<String, Object> sseResponse(String description) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("description", description);
        Map<String, Object> media = new LinkedHashMap<>();
        media.put("schema", simpleType("string"));
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("text/event-stream", media);
        resp.put("content", content);
        return resp;
    }

    private static Map<String, Object> binaryImageResponse(String description) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("description", description);
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "string");
        schema.put("format", "binary");
        Map<String, Object> media = new LinkedHashMap<>();
        media.put("schema", schema);
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("image/*", media);
        resp.put("content", content);
        return resp;
    }

    private static Map<String, Object> plainTextResponse(String description) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("description", description);
        Map<String, Object> media = new LinkedHashMap<>();
        media.put("schema", simpleType("string"));
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("text/plain", media);
        resp.put("content", content);
        return resp;
    }

    private static Map<String, Object> schemaObj(String type) {
        if ("array".equals(type)) {
            Map<String, Object> schema = new LinkedHashMap<>();
            schema.put("type", "array");
            schema.put("items", simpleType("object"));
            return schema;
        }
        return simpleType(type);
    }

    private static Map<String, Object> errorResponse(String description) {
        return jsonResponse(description, schemaRef("ErrorResponse"));
    }

    private static Map<String, Object> rateLimitResponse(String description) {
        Map<String, Object> resp = jsonResponse(description, schemaRef("RateLimitExceededResponse"));
        Map<String, Object> headers = new LinkedHashMap<>();
        headers.put("X-RateLimit-Limit", headerRef("X-RateLimit-Limit"));
        headers.put("X-RateLimit-Remaining", headerRef("X-RateLimit-Remaining"));
        headers.put("Retry-After", headerRef("Retry-After"));
        resp.put("headers", headers);
        return resp;
    }

    private static Map<String, Object> responseHeader(String description, String type) {
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("description", description);
        header.put("schema", simpleType(type));
        return header;
    }

    private static Map<String, Object> headerRef(String headerName) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("$ref", "#/components/headers/" + headerName);
        return ref;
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

    private static Map<String, Object> objectSchema() {
        return simpleType("object");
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
