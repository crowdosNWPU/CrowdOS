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

import cn.crowdos.server.config.FieldPasscodeFilter;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.DemoClearRequest;
import cn.crowdos.server.model.DemoClearResponse;
import cn.crowdos.server.model.DemoSeedResponse;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ManualAssignRequest;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.MediaUploadRequest;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.V18Models;
import cn.crowdos.server.model.V183GovernanceModels;
import cn.crowdos.server.service.AutoSandboxService;
import cn.crowdos.server.service.FieldDeploymentService;
import cn.crowdos.server.service.LiveCrowdService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * REST controller exposing one-click NWPU Chang'an Campus demo scene seeding
 * ({@code POST /api/v1/demo/seed}) and selective or full scene cleanup
 * ({@code POST /api/v1/demo/clear}).
 */
@RestController
@RequestMapping("/api/v1/demo")
public class DemoController {

    private static final int DEMO_PHOTO_WIDTH = 640;
    private static final int DEMO_PHOTO_HEIGHT = 400;
    private static volatile String cachedCampusPhotoBase64;

    private final LiveCrowdService liveCrowdService;
    private final FieldDeploymentService fieldDeploymentService;
    private final AutoSandboxService autoSandboxService;

    @Autowired
    public DemoController(
            LiveCrowdService liveCrowdService,
            ObjectProvider<FieldDeploymentService> fieldDeploymentServiceProvider,
            ObjectProvider<AutoSandboxService> autoSandboxServiceProvider) {
        this(
                liveCrowdService,
                fieldDeploymentServiceProvider == null ? null : fieldDeploymentServiceProvider.getIfAvailable(),
                autoSandboxServiceProvider == null ? null : autoSandboxServiceProvider.getIfAvailable()
        );
    }

    public DemoController(
            LiveCrowdService liveCrowdService,
            FieldDeploymentService fieldDeploymentService) {
        this(liveCrowdService, fieldDeploymentService, (AutoSandboxService) null);
    }

    public DemoController(
            LiveCrowdService liveCrowdService,
            FieldDeploymentService fieldDeploymentService,
            AutoSandboxService autoSandboxService) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
        this.fieldDeploymentService = fieldDeploymentService;
        this.autoSandboxService = autoSandboxService;
    }

    /**
     * Strictly read-only public endpoint reporting whether Auto-Sandbox mode and auth-settings lock
     * are enabled along with the active visitor workspace status.
     */
    @GetMapping("/sandbox-status")
    public V183GovernanceModels.SandboxStatusResponse getSandboxStatus(
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        String resolvedWorkspace = WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest);
        if (autoSandboxService == null) {
            V183GovernanceModels.SandboxStatusResponse fallback = new V183GovernanceModels.SandboxStatusResponse();
            fallback.setAutoSandbox(false);
            fallback.setLockAuthSettings(false);
            fallback.setSandboxTtlHours(24);
            fallback.setCurrentWorkspaceId(resolvedWorkspace);
            fallback.setIsGuestWorkspace(AutoSandboxService.isGuestWorkspaceId(resolvedWorkspace));
            return fallback;
        }
        return autoSandboxService.getSandboxStatus(resolvedWorkspace);
    }

    /**
     * Publicly creates (or resets) an isolated guest sandbox workspace ({@code ws-guest-<8hex>})
     * and optionally seeds isolated NWPU campus demo tasks inside it.
     */
    @PostMapping("/sandbox-session")
    public V183GovernanceModels.SandboxSessionResponse createSandboxSession(
            @RequestBody(required = false) V183GovernanceModels.SandboxSessionRequest request,
            HttpServletRequest httpRequest) {
        if (autoSandboxService == null) {
            throw new IllegalStateException("AutoSandboxService is not configured");
        }
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        String clientIp = FieldPasscodeFilter.resolveClientIp(httpRequest);
        return autoSandboxService.createSandboxSession(
                request,
                this::seedIsolatedSandboxTasks,
                actor,
                clientIp
        );
    }

    private void seedIsolatedSandboxTasks(String guestWorkspaceId) {
        CreateTaskRequest task1Req = new CreateTaskRequest();
        task1Req.setTitle("长安校区图书馆南门积水与指示牌核查（体验沙盒）");
        task1Req.setDescription("访客独立体验沙盒示例任务：核查长安校区图书馆南门雨后积水与引导指示牌。");
        task1Req.setLatitude(Double.valueOf(34.0320));
        task1Req.setLongitude(Double.valueOf(108.7650));
        task1Req.setGeofenceMeters(Double.valueOf(120.0));
        task1Req.setCoordinateMode("GEO");
        task1Req.setTaskType("PHOTO");
        task1Req.setRewardPool(Double.valueOf(45.0));
        task1Req.setMinSubmissions(Integer.valueOf(2));
        task1Req.setVerificationMode("MANUAL_REVIEW");
        task1Req.setOpenForClaim(Boolean.TRUE);
        task1Req.setRequireWatermark(Boolean.TRUE);
        task1Req.setRequireSecondReview(Boolean.TRUE);
        task1Req.setRequiredSkills(Arrays.asList("photo", "gps"));
        task1Req.setAnnotationLabels(Arrays.asList("积水区域", "校园路牌", "障碍物"));
        task1Req.setSlaMinutes(Integer.valueOf(90));
        task1Req.setWorkspaceId(guestWorkspaceId);
        liveCrowdService.createTask(task1Req);

        CreateTaskRequest task2Req = new CreateTaskRequest();
        task2Req.setTitle("启真湖畔共享单车规范停放巡查（体验沙盒）");
        task2Req.setDescription("访客独立体验沙盒示例任务：巡查启真湖东侧步道共享单车停放秩序。");
        task2Req.setLatitude(Double.valueOf(34.0335));
        task2Req.setLongitude(Double.valueOf(108.7636));
        task2Req.setGeofenceMeters(Double.valueOf(150.0));
        task2Req.setCoordinateMode("GEO");
        task2Req.setTaskType("PHOTO");
        task2Req.setRewardPool(Double.valueOf(30.0));
        task2Req.setMinSubmissions(Integer.valueOf(2));
        task2Req.setVerificationMode("MANUAL_REVIEW");
        task2Req.setOpenForClaim(Boolean.TRUE);
        task2Req.setRequiredSkills(Arrays.asList("photo", "gps"));
        task2Req.setAnnotationLabels(Arrays.asList("违规停放单车", "规范停车区"));
        task2Req.setSlaMinutes(Integer.valueOf(120));
        task2Req.setWorkspaceId(guestWorkspaceId);
        liveCrowdService.createTask(task2Req);
    }

    /**
     * Seeds a ready-to-explore NWPU Chang'an Campus demonstration scene with 2 human field workers
     * ({@code 林小航}, {@code 张星宇}), 2 GEO tasks (one dual-review photo inspection task with 2D
     * annotation palette and one open-hall bike patrol task), 1 valid generated PNG campus photo,
     * and 1 submission annotated with 2 normalized 2D bounding boxes.
     *
     * @param workspaceId optional workspace ID override
     * @param httpRequest active HTTP servlet request
     * @return seeded counts and refreshed system snapshot
     */
    @PostMapping("/seed")
    public DemoSeedResponse seedDemoScene(
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        String resolvedWorkspace = WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest);

        // 1. Seed 2 NWPU Chang'an Campus human demo workers
        RegisterParticipantRequest worker1Req = new RegisterParticipantRequest();
        worker1Req.setName("林小航");
        worker1Req.setKind("HUMAN");
        worker1Req.setNodeType("HUMAN");
        worker1Req.setLatitude(Double.valueOf(34.0321));
        worker1Req.setLongitude(Double.valueOf(108.7652));
        worker1Req.setLocationAccuracyMeters(Double.valueOf(5.0));
        worker1Req.setSkills(Arrays.asList("photo", "gps", "noise"));
        worker1Req.setReliability(Double.valueOf(0.95));
        worker1Req.setBidCost(Double.valueOf(8.0));
        LiveParticipantView worker1 = liveCrowdService.registerParticipant(worker1Req);

        RegisterParticipantRequest worker2Req = new RegisterParticipantRequest();
        worker2Req.setName("张星宇");
        worker2Req.setKind("HUMAN");
        worker2Req.setNodeType("HUMAN");
        worker2Req.setLatitude(Double.valueOf(34.0334));
        worker2Req.setLongitude(Double.valueOf(108.7638));
        worker2Req.setLocationAccuracyMeters(Double.valueOf(6.0));
        worker2Req.setSkills(Arrays.asList("photo", "gps", "air"));
        worker2Req.setReliability(Double.valueOf(0.92));
        worker2Req.setBidCost(Double.valueOf(10.0));
        liveCrowdService.registerParticipant(worker2Req);

        // 2. Seed 2 NWPU Chang'an Campus GEO tasks
        CreateTaskRequest task1Req = new CreateTaskRequest();
        task1Req.setTitle("长安校区图书馆南门积水与指示牌核查");
        task1Req.setDescription("核查长安校区图书馆南门雨后路面低洼积水情况及周边校园引导指示牌清晰度，拍摄现场照片并完成 2D 标注框质检。");
        task1Req.setLatitude(Double.valueOf(34.0320));
        task1Req.setLongitude(Double.valueOf(108.7650));
        task1Req.setGeofenceMeters(Double.valueOf(120.0));
        task1Req.setCoordinateMode("GEO");
        task1Req.setTaskType("PHOTO");
        task1Req.setRewardPool(Double.valueOf(45.0));
        task1Req.setMinSubmissions(Integer.valueOf(2));
        task1Req.setVerificationMode("MANUAL_REVIEW");
        task1Req.setOpenForClaim(Boolean.TRUE);
        task1Req.setRequireWatermark(Boolean.TRUE);
        task1Req.setRequireSecondReview(Boolean.TRUE);
        task1Req.setRequiredSkills(Arrays.asList("photo", "gps"));
        task1Req.setAnnotationLabels(Arrays.asList("积水区域", "校园路牌", "障碍物"));
        task1Req.setSlaMinutes(Integer.valueOf(90));
        task1Req.setWorkspaceId(resolvedWorkspace);
        LiveTaskView task1 = liveCrowdService.createTask(task1Req);

        CreateTaskRequest task2Req = new CreateTaskRequest();
        task2Req.setTitle("启真湖畔共享单车规范停放巡查");
        task2Req.setDescription("巡查启真湖东侧步道及教学区入口共享单车停放秩序，核验是否存在占用消防通道或盲道情况。");
        task2Req.setLatitude(Double.valueOf(34.0335));
        task2Req.setLongitude(Double.valueOf(108.7636));
        task2Req.setGeofenceMeters(Double.valueOf(150.0));
        task2Req.setCoordinateMode("GEO");
        task2Req.setTaskType("PHOTO");
        task2Req.setRewardPool(Double.valueOf(30.0));
        task2Req.setMinSubmissions(Integer.valueOf(2));
        task2Req.setVerificationMode("MANUAL_REVIEW");
        task2Req.setOpenForClaim(Boolean.TRUE);
        task2Req.setRequireWatermark(Boolean.FALSE);
        task2Req.setRequireSecondReview(Boolean.FALSE);
        task2Req.setRequiredSkills(Arrays.asList("photo", "gps"));
        task2Req.setAnnotationLabels(Arrays.asList("违规停放单车", "规范停车区"));
        task2Req.setSlaMinutes(Integer.valueOf(120));
        task2Req.setWorkspaceId(resolvedWorkspace);
        liveCrowdService.createTask(task2Req);

        // Assign task 1 to 林小航 so the live map shows an active edge while task 2 remains open for claim
        ManualAssignRequest assignReq = new ManualAssignRequest();
        assignReq.setParticipantIds(Collections.singletonList(worker1.getId()));
        assignReq.setForce(Boolean.TRUE);
        assignReq.setNote("Demo scene initial dispatch");
        liveCrowdService.manualAssign(task1.getId(), assignReq);

        // 3. Upload 1 valid generated PNG campus photo via FieldDeploymentService
        String mediaId = null;
        if (fieldDeploymentService != null) {
            MediaUploadRequest mediaReq = new MediaUploadRequest();
            mediaReq.setParticipantId(worker1.getId());
            mediaReq.setTaskId(task1.getId());
            mediaReq.setFileName("nwpu-changan-library-south.png");
            mediaReq.setContentType("image/png");
            mediaReq.setWidth(Integer.valueOf(DEMO_PHOTO_WIDTH));
            mediaReq.setHeight(Integer.valueOf(DEMO_PHOTO_HEIGHT));
            mediaReq.setCaption("长安校区图书馆南门实景核查照片（演示样例）");
            mediaReq.setClientGpsLat(Double.valueOf(34.03205));
            mediaReq.setClientGpsLng(Double.valueOf(108.76505));
            mediaReq.setClientTakenAt(Long.valueOf(System.currentTimeMillis()));
            mediaReq.setClientDevice("CrowdOS Demo Field Terminal");
            mediaReq.setDataBase64(getCampusDemoPhotoBase64());
            MediaItemView uploaded = fieldDeploymentService.uploadMedia(mediaReq);
            mediaId = uploaded != null ? uploaded.getId() : null;
        }

        // 4. Create 1 submission on task 1 and attach 2 normalized 2D bounding boxes
        SubmitDataRequest submitReq = new SubmitDataRequest();
        submitReq.setParticipantId(worker1.getId());
        submitReq.setCategoryValue("积水区域");
        submitReq.setPayload("图书馆南门西侧石板路有明显雨后积水，右侧校园指示牌轻微反光但清晰可读。");
        submitReq.setSubmittedLat(Double.valueOf(34.03205));
        submitReq.setSubmittedLng(Double.valueOf(108.76505));
        submitReq.setGpsAccuracyMeters(Double.valueOf(6.5));
        submitReq.setAutoEvaluate(Boolean.FALSE);
        if (mediaId != null) {
            submitReq.setMediaId(mediaId);
            submitReq.setMediaIds(Collections.singletonList(mediaId));
        }
        SubmissionAckResponse ack = liveCrowdService.submitData(task1.getId(), submitReq);
        String submissionId = (ack != null && ack.getSubmission() != null)
                ? ack.getSubmission().getSubmissionId()
                : null;

        if (submissionId != null && !submissionId.trim().isEmpty()) {
            V18Models.AnnotationBox box1 = new V18Models.AnnotationBox();
            box1.setLabel("积水区域");
            box1.setX(0.14);
            box1.setY(0.58);
            box1.setWidth(0.36);
            box1.setHeight(0.24);
            box1.setConfidence(Double.valueOf(0.96));

            V18Models.AnnotationBox box2 = new V18Models.AnnotationBox();
            box2.setLabel("校园路牌");
            box2.setX(0.62);
            box2.setY(0.22);
            box2.setWidth(0.22);
            box2.setHeight(0.34);
            box2.setConfidence(Double.valueOf(0.94));

            V18Models.SaveAnnotationsRequest annReq = new V18Models.SaveAnnotationsRequest(
                    Arrays.asList(box1, box2),
                    "Demo Seeder"
            );
            liveCrowdService.saveSubmissionAnnotations(task1.getId(), submissionId, annReq);
        }

        SystemSnapshotResponse snapshot = liveCrowdService.getSnapshot(resolvedWorkspace);
        return new DemoSeedResponse(
                2,
                2,
                1,
                "已成功生成西工大长安校区演示场景（2 名采集员、2 条实景任务、1 份含 2D 标注框的照片提交）",
                snapshot
        );
    }

    /**
     * Clears either virtual simulation participants only ({@code clearVirtualOnly=true})
     * or all active tasks, participants, and trajectories ({@code clearAll=true}).
     *
     * @param request     clear mode options (defaults to {@code clearAll=true} when omitted)
     * @param workspaceId optional workspace ID for the returned snapshot
     * @param httpRequest active HTTP servlet request
     * @return removed counts and refreshed snapshot
     */
    @PostMapping("/clear")
    public DemoClearResponse clearDemoData(
            @RequestBody(required = false) DemoClearRequest request,
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        String resolvedWorkspace = WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest);
        boolean clearVirtualOnly = request != null && Boolean.TRUE.equals(request.getClearVirtualOnly());
        boolean clearAll = request == null
                || (!clearVirtualOnly && (request.getClearAll() == null || request.getClearAll().booleanValue()));

        if (clearVirtualOnly) {
            int removedParticipants = 0;
            List<LiveParticipantView> participants = liveCrowdService.listParticipants();
            for (LiveParticipantView p : participants) {
                if (p != null && !"HUMAN".equalsIgnoreCase(p.getKind())) {
                    liveCrowdService.deleteParticipant(p.getId(), false);
                    removedParticipants++;
                }
            }
            SystemSnapshotResponse snapshot = liveCrowdService.getSnapshot(resolvedWorkspace);
            return new DemoClearResponse(
                    removedParticipants,
                    0,
                    "已清理 " + removedParticipants + " 名虚拟仿真节点，保留真人采集员与任务",
                    snapshot
            );
        }

        if (clearAll) {
            int removedParticipants = liveCrowdService.listParticipants().size();
            int removedTasks = liveCrowdService.listTasks("all").size();
            liveCrowdService.resetAll();
            SystemSnapshotResponse snapshot = liveCrowdService.getSnapshot(resolvedWorkspace);
            return new DemoClearResponse(
                    removedParticipants,
                    removedTasks,
                    "已清空当前活跃场次的 " + removedTasks + " 条任务与 " + removedParticipants + " 名在线节点",
                    snapshot
            );
        }

        SystemSnapshotResponse snapshot = liveCrowdService.getSnapshot(resolvedWorkspace);
        return new DemoClearResponse(0, 0, "未选择清理范围，未删除任何数据", snapshot);
    }

    private static String getCampusDemoPhotoBase64() {
        String cached = cachedCampusPhotoBase64;
        if (cached == null) {
            synchronized (DemoController.class) {
                cached = cachedCampusPhotoBase64;
                if (cached == null) {
                    byte[] pngBytes = generateCampusDemoPng(DEMO_PHOTO_WIDTH, DEMO_PHOTO_HEIGHT);
                    cached = Base64.getEncoder().encodeToString(pngBytes);
                    cachedCampusPhotoBase64 = cached;
                }
            }
        }
        return cached;
    }

    /**
     * Generates a pure-JDK valid RGB PNG depicting a stylized NWPU Chang'an Campus library south
     * plaza scene with a reflective puddle (matching bbox 1) and navy campus signpost (matching bbox 2).
     */
    private static byte[] generateCampusDemoPng(int width, int height) {
        byte[] rawScanlines = new byte[height * (1 + width * 3)];
        int stride = 1 + width * 3;
        for (int y = 0; y < height; y++) {
            int rowStart = y * stride;
            rawScanlines[rowStart] = 0; // PNG filter type 0 (None)
            for (int x = 0; x < width; x++) {
                int r;
                int g;
                int b;

                if (y < 195) {
                    // Daylight sky gradient
                    double t = y / 195.0;
                    r = (int) (122 + 98 * t);
                    g = (int) (182 + 56 * t);
                    b = (int) (242 + 12 * t);
                    // Library facade silhouette in upper left/center
                    if (x >= 36 && x <= 345 && y >= 92) {
                        boolean windowBand = (y >= 112 && y <= 132) || (y >= 150 && y <= 170);
                        boolean mullion = ((x - 36) % 24) < 5;
                        if (windowBand && !mullion) {
                            r = 92;
                            g = 136;
                            b = 176;
                        } else {
                            r = 216;
                            g = 205;
                            b = 188;
                        }
                    }
                    // Campus trees along horizon
                    if (x >= 352 && x <= 620 && y >= 145) {
                        r = 68;
                        g = 128;
                        b = 84;
                    }
                } else {
                    // Plaza stone pavement with subtle tile seams
                    boolean seam = ((x % 40) == 0) || (((y - 195) % 28) == 0);
                    int base = seam ? 166 : 196;
                    r = base;
                    g = base + 3;
                    b = base + 8;
                }

                // Puddle ellipse inside bbox 1: x in [0.14..0.50] (90..320), y in [0.58..0.82] (232..328)
                double px = (x - 205.0) / 108.0;
                double py = (y - 280.0) / 42.0;
                double distSq = px * px + py * py;
                if (distSq <= 1.0) {
                    double shimmer = Math.sin(x * 0.08 + y * 0.14) * 10.0;
                    r = clampByte((int) (68 + 30 * (1.0 - distSq) + shimmer));
                    g = clampByte((int) (136 + 38 * (1.0 - distSq) + shimmer));
                    b = clampByte((int) (202 + 28 * (1.0 - distSq) + shimmer));
                }

                // Campus signpost inside bbox 2: x in [0.62..0.84] (397..538), y in [0.22..0.56] (88..224)
                if (x >= 460 && x <= 474 && y >= 170 && y <= 232) {
                    // Metallic support pole
                    r = 108;
                    g = 118;
                    b = 130;
                }
                if (x >= 404 && x <= 532 && y >= 94 && y <= 176) {
                    boolean border = x <= 408 || x >= 528 || y <= 98 || y >= 172;
                    boolean textBar = (x >= 420 && x <= 512 && y >= 114 && y <= 124)
                            || (x >= 420 && x <= 496 && y >= 136 && y <= 144)
                            || (x >= 420 && x <= 480 && y >= 154 && y <= 160);
                    if (border || textBar) {
                        r = 242;
                        g = 246;
                        b = 252;
                    } else {
                        // NWPU aerospace navy blue
                        r = 16;
                        g = 66;
                        b = 148;
                    }
                }

                int off = rowStart + 1 + x * 3;
                rawScanlines[off] = (byte) r;
                rawScanlines[off + 1] = (byte) g;
                rawScanlines[off + 2] = (byte) b;
            }
        }

        byte[] compressed = zlibCompress(rawScanlines);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(compressed.length + 128);
            out.write(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});

            ByteArrayOutputStream ihdr = new ByteArrayOutputStream(13);
            DataOutputStream ihdrData = new DataOutputStream(ihdr);
            ihdrData.writeInt(width);
            ihdrData.writeInt(height);
            ihdrData.writeByte(8); // bit depth
            ihdrData.writeByte(2); // RGB color type
            ihdrData.writeByte(0); // compression
            ihdrData.writeByte(0); // filter
            ihdrData.writeByte(0); // interlace
            ihdrData.flush();

            writePngChunk(out, "IHDR", ihdr.toByteArray());
            writePngChunk(out, "IDAT", compressed);
            writePngChunk(out, "IEND", new byte[0]);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to generate demo PNG image", ex);
        }
    }

    private static byte[] zlibCompress(byte[] input) {
        Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION);
        try {
            deflater.setInput(input);
            deflater.finish();
            ByteArrayOutputStream bos = new ByteArrayOutputStream(Math.max(1024, input.length / 8));
            byte[] buf = new byte[4096];
            while (!deflater.finished()) {
                int count = deflater.deflate(buf);
                if (count > 0) {
                    bos.write(buf, 0, count);
                }
            }
            return bos.toByteArray();
        } finally {
            deflater.end();
        }
    }

    private static void writePngChunk(ByteArrayOutputStream out, String type, byte[] data) throws IOException {
        DataOutputStream dos = new DataOutputStream(out);
        byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        dos.writeInt(data.length);
        dos.write(typeBytes);
        dos.write(data);
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        dos.writeInt((int) crc.getValue());
        dos.flush();
    }

    private static int clampByte(int value) {
        if (value < 0) {
            return 0;
        }
        if (value > 255) {
            return 255;
        }
        return value;
    }
}
