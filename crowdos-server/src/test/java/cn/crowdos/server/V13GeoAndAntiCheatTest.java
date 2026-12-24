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
package cn.crowdos.server;

import cn.crowdos.dataservice.feedback.QualityFeedbackService;
import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.sensor.SensorPipelineService;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.config.CrowdOSAuthProperties;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.MediaUploadRequest;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.service.FieldDeploymentServiceImpl;
import cn.crowdos.server.service.GeoUtils;
import cn.crowdos.server.service.ImageAntiCheatAnalyzer;
import cn.crowdos.server.service.LiveCrowdServiceImpl;
import cn.crowdos.server.service.RuntimeStateStore;
import cn.crowdos.server.service.SseEventHubImpl;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.dataset.DatasetRegistry;
import cn.crowdos.starter.CrowdOSProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit & integration tests for CrowdOS v1.3.0 global WGS84 geo utilities,
 * pure-JDK JPEG EXIF parser, SHA-256 duplicate image detection, stale photo warning,
 * and H2 Schema v4 restart persistence.
 */
class V13GeoAndAntiCheatTest {

    @Test
    void geoUtilsComputesAccurateHaversineMetersAndProjections() {
        assertTrue(GeoUtils.isValidLatLng(Double.valueOf(39.9042), Double.valueOf(116.4074)));
        assertFalse(GeoUtils.isValidLatLng(Double.valueOf(95.0), Double.valueOf(116.4)));
        assertFalse(GeoUtils.isValidLatLng(null, Double.valueOf(116.4)));

        // Xi'an Chang'an campus to Youyi campus (~26.5 km)
        double campusGap = GeoUtils.haversineMeters(34.0320, 108.7650, 34.2430, 108.9120);
        assertTrue(campusGap > 24_000.0 && campusGap < 29_000.0, "Unexpected distance: " + campusGap);

        // ~111.3m north along meridian (0.001 degree latitude)
        double localStep = GeoUtils.haversineMeters(35.6812, 139.7671, 35.6822, 139.7671);
        assertTrue(localStep > 105.0 && localStep < 118.0, "Unexpected 0.001 deg step: " + localStep);

        double[] projected = GeoUtils.projectToLogicalGrid(35.6812, 139.7671, 35.6812, 139.7671);
        assertEquals(50.0, projected[0], 0.01);
        assertEquals(50.0, projected[1], 0.01);
    }

    @Test
    void exifAnalyzerParsesLittleAndBigEndianJpegMetadataAndHandlesMalformedGracefully() {
        String dtStr = "2026:12:24 14:35:20";
        byte[] leJpeg = buildSyntheticExifJpeg(true, "CrowdCam", "FieldPro 5G", dtStr, 34.0320, 108.7650);
        ImageAntiCheatAnalyzer.ImageForensics leRes = ImageAntiCheatAnalyzer.analyze(leJpeg);
        assertEquals(64, leRes.getSha256().length());
        assertEquals(ImageAntiCheatAnalyzer.EXIF_SOURCE_VERIFIED, leRes.getExifSource());
        assertEquals("CrowdCam FieldPro 5G", leRes.getExifDevice());
        assertNotNull(leRes.getExifTakenAt());
        long expectedMs = LocalDateTime.parse(dtStr, DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss"))
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        assertEquals(expectedMs, leRes.getExifTakenAt().longValue());
        assertEquals(34.0320, leRes.getExifLat().doubleValue(), 0.001);
        assertEquals(108.7650, leRes.getExifLng().doubleValue(), 0.001);

        byte[] beJpeg = buildSyntheticExifJpeg(false, "Nikon", "Z6", dtStr, -33.8688, -151.2093);
        ImageAntiCheatAnalyzer.ImageForensics beRes = ImageAntiCheatAnalyzer.analyze(beJpeg);
        assertEquals(ImageAntiCheatAnalyzer.EXIF_SOURCE_VERIFIED, beRes.getExifSource());
        assertEquals("Nikon Z6", beRes.getExifDevice());
        assertEquals(-33.8688, beRes.getExifLat().doubleValue(), 0.001);
        assertEquals(-151.2093, beRes.getExifLng().doubleValue(), 0.001);

        // Non-JPEG & truncated payloads never throw
        ImageAntiCheatAnalyzer.ImageForensics pngRes = ImageAntiCheatAnalyzer.analyze(
                "NOT-A-JPEG-BYTES".getBytes(StandardCharsets.UTF_8)
        );
        assertEquals(ImageAntiCheatAnalyzer.EXIF_SOURCE_NONE, pngRes.getExifSource());
        assertNull(pngRes.getExifTakenAt());

        ImageAntiCheatAnalyzer.ImageForensics truncated = ImageAntiCheatAnalyzer.analyze(
                new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1, 0x00, 0x10}
        );
        assertEquals(ImageAntiCheatAnalyzer.EXIF_SOURCE_NONE, truncated.getExifSource());
    }

    @Test
    void geoGeofenceDuplicateImageAndStaleExifPersistAcrossH2Restart(@TempDir Path tempDir) {
        RuntimeStateStore store1 = new RuntimeStateStore(tempDir, CrowdOSProperties.StorageType.H2);
        SseEventHubImpl hub1 = new SseEventHubImpl();
        FieldDeploymentServiceImpl field1 = new FieldDeploymentServiceImpl(
                null, store1, hub1, null, null
        );
        Kernel.shutdown();
        CrowdKernel kernel1 = Kernel.getKernel();
        LiveCrowdServiceImpl live1 = new LiveCrowdServiceImpl(
                kernel1, null, new QualityEvaluatorRegistry(), null,
                new SensorPipelineService(), new BenchmarkRunner(), new DatasetRegistry(),
                hub1, store1, null, field1
        );

        // Create two global WGS84 tasks in Tokyo (100m geofence)
        CreateTaskRequest t1Req = new CreateTaskRequest();
        t1Req.setTitle("Tokyo Station North Exit");
        t1Req.setLatitude(Double.valueOf(35.681236));
        t1Req.setLongitude(Double.valueOf(139.767125));
        t1Req.setGeofenceMeters(Double.valueOf(100.0));
        t1Req.setVerificationMode("MANUAL_REVIEW");
        LiveTaskView t1 = live1.createTask(t1Req);
        assertEquals("GEO", t1.getCoordinateMode());
        assertEquals(35.681236, t1.getLatitude().doubleValue(), 1e-6);
        assertEquals(100.0, t1.getGeofenceMeters().doubleValue(), 1e-6);

        CreateTaskRequest t2Req = new CreateTaskRequest();
        t2Req.setTitle("Marunouchi Plaza");
        t2Req.setLatitude(Double.valueOf(35.682000));
        t2Req.setLongitude(Double.valueOf(139.765000));
        t2Req.setGeofenceMeters(Double.valueOf(100.0));
        t2Req.setVerificationMode("MANUAL_REVIEW");
        LiveTaskView t2 = live1.createTask(t2Req);

        RegisterParticipantRequest wReq = new RegisterParticipantRequest();
        wReq.setName("FieldWorker-Tokyo");
        wReq.setLatitude(Double.valueOf(35.681300));
        wReq.setLongitude(Double.valueOf(139.767100));
        wReq.setSkills(Collections.singletonList("photo"));
        LiveParticipantView worker = live1.registerParticipant(wReq);
        assertEquals(35.6813, worker.getLatitude().doubleValue(), 1e-5);

        // Fresh photo taken right now inside fence
        String freshTs = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")
                .format(LocalDateTime.ofInstant(Instant.now(), ZoneId.systemDefault()));
        byte[] freshJpeg = buildSyntheticExifJpeg(true, "Pixel", "9 Pro", freshTs, 35.681300, 139.767100);

        MediaUploadRequest up1 = new MediaUploadRequest();
        up1.setParticipantId(worker.getId());
        up1.setTaskId(t1.getId());
        up1.setContentType("image/jpeg");
        up1.setFileName("station.jpg");
        up1.setDataBase64(Base64.getEncoder().encodeToString(freshJpeg));
        MediaItemView media1 = field1.uploadMedia(up1);
        assertNull(media1.getDuplicateOfMediaId());
        assertEquals(ImageAntiCheatAnalyzer.EXIF_SOURCE_VERIFIED, media1.getExifSource());

        SubmitDataRequest sub1Req = new SubmitDataRequest();
        sub1Req.setParticipantId(worker.getId());
        sub1Req.setMediaId(media1.getId());
        sub1Req.setSubmittedLat(Double.valueOf(35.681300));
        sub1Req.setSubmittedLng(Double.valueOf(139.767100));
        sub1Req.setGpsAccuracyMeters(Double.valueOf(8.5));
        SubmissionAckResponse ack1 = live1.submitData(t1.getId(), sub1Req);
        TaskSubmission s1 = ack1.getSubmission();
        assertFalse(Boolean.TRUE.equals(s1.getDistanceWarning()));
        assertTrue(s1.getDistanceMeters().doubleValue() < 20.0);
        assertEquals("Pixel 9 Pro", s1.getExifDevice());
        assertNull(s1.getDuplicateMediaId());

        // Re-upload EXACT SAME photo bytes on t2 from 800m away + stale photo test
        MediaUploadRequest up2 = new MediaUploadRequest();
        up2.setParticipantId(worker.getId());
        up2.setTaskId(t2.getId());
        up2.setContentType("image/jpeg");
        up2.setFileName("station-copy.jpg");
        up2.setDataBase64(Base64.getEncoder().encodeToString(freshJpeg));
        MediaItemView media2 = field1.uploadMedia(up2);
        assertEquals(media1.getId(), media2.getDuplicateOfMediaId());
        assertEquals(t1.getId(), media2.getDuplicateOfTaskId());

        SubmitDataRequest sub2Req = new SubmitDataRequest();
        sub2Req.setParticipantId(worker.getId());
        sub2Req.setMediaId(media2.getId());
        sub2Req.setSubmittedLat(Double.valueOf(35.690000)); // ~900m north -> OUT_OF_GEOFENCE
        sub2Req.setSubmittedLng(Double.valueOf(139.765000));
        sub2Req.setClientTakenAt(Long.valueOf(System.currentTimeMillis() - 172_800_000L)); // 48h old
        SubmissionAckResponse ack2 = live1.submitData(t2.getId(), sub2Req);
        TaskSubmission s2 = ack2.getSubmission();
        assertTrue(Boolean.TRUE.equals(s2.getDistanceWarning()));
        assertTrue(s2.getDistanceMeters().doubleValue() > 800.0);
        assertEquals(media1.getId(), s2.getDuplicateMediaId());
        List<String> flags = s2.getAntiCheatFlags();
        assertNotNull(flags);
        assertTrue(flags.contains("OUT_OF_GEOFENCE"));
        assertTrue(flags.contains("DUPLICATE_IMAGE"));

        // Upload genuinely stale EXIF photo (2022) and verify STALE_PHOTO flag
        byte[] oldJpeg = buildSyntheticExifJpeg(true, "OldPhone", "X1", "2022:05:01 10:00:00", 35.6820, 139.7650);
        MediaUploadRequest up3 = new MediaUploadRequest();
        up3.setParticipantId(worker.getId());
        up3.setTaskId(t2.getId());
        up3.setContentType("image/jpeg");
        up3.setFileName("old.jpg");
        up3.setDataBase64(Base64.getEncoder().encodeToString(oldJpeg));
        MediaItemView media3 = field1.uploadMedia(up3);

        SubmitDataRequest sub3Req = new SubmitDataRequest();
        sub3Req.setParticipantId(worker.getId());
        sub3Req.setMediaId(media3.getId());
        sub3Req.setSubmittedLat(Double.valueOf(35.682000));
        sub3Req.setSubmittedLng(Double.valueOf(139.765000));
        SubmissionAckResponse ack3 = live1.submitData(t2.getId(), sub3Req);
        assertTrue(Boolean.TRUE.equals(ack3.getSubmission().getStalePhotoWarning()));
        assertTrue(ack3.getSubmission().getAntiCheatFlags().contains("STALE_PHOTO"));

        // Restart from H2 on same tempDir and assert full recovery
        Kernel.shutdown();
        RuntimeStateStore store2 = new RuntimeStateStore(tempDir, CrowdOSProperties.StorageType.H2);
        SseEventHubImpl hub2 = new SseEventHubImpl();
        FieldDeploymentServiceImpl field2 = new FieldDeploymentServiceImpl(
                null, store2, hub2, null, null
        );
        LiveCrowdServiceImpl live2 = new LiveCrowdServiceImpl(
                Kernel.getKernel(), null, new QualityEvaluatorRegistry(), null,
                new SensorPipelineService(), new BenchmarkRunner(), new DatasetRegistry(),
                hub2, store2, null, field2
        );
        LiveTaskView restoredT2 = live2.getTask(t2.getId());
        assertEquals("GEO", restoredT2.getCoordinateMode());
        assertEquals(35.6820, restoredT2.getLatitude().doubleValue(), 1e-5);
        assertEquals(2, restoredT2.getSubmissions().size());
        assertEquals(media1.getId(), restoredT2.getSubmissions().get(0).getDuplicateMediaId());
        assertTrue(Boolean.TRUE.equals(restoredT2.getSubmissions().get(1).getStalePhotoWarning()));
    }

    /**
     * Constructs a minimal valid JPEG containing an APP1 EXIF segment with Make, Model,
     * DateTimeOriginal, and WGS84 GPS DMS rational triplets.
     */
    static byte[] buildSyntheticExifJpeg(
            boolean littleEndian,
            String make,
            String model,
            String dateTimeOriginal,
            double lat,
            double lng) {
        ByteArrayOutputStream tiff = new ByteArrayOutputStream();
        // Header (8 bytes)
        tiff.write(littleEndian ? 'I' : 'M');
        tiff.write(littleEndian ? 'I' : 'M');
        writeU16(tiff, 42, littleEndian);
        writeU32(tiff, 8, littleEndian); // IFD0 starts at 8

        byte[] makeBytes = (make + "\0").getBytes(StandardCharsets.US_ASCII);
        byte[] modelBytes = (model + "\0").getBytes(StandardCharsets.US_ASCII);
        byte[] dtBytes = (dateTimeOriginal + "\0").getBytes(StandardCharsets.US_ASCII);

        // IFD0 at 8: 4 entries -> 2 + 4*12 + 4 = 54 bytes -> ends at 62
        int exifIfdOffset = 62;
        // ExifIFD at 62: 1 entry -> 2 + 12 + 4 = 18 bytes -> ends at 80
        int gpsIfdOffset = 80;
        // GPSIFD at 80: 4 entries -> 2 + 4*12 + 4 = 54 bytes -> ends at 134
        int dataOffset = 134;

        int makeOff = dataOffset;
        int modelOff = makeOff + makeBytes.length;
        int dtOff = modelOff + modelBytes.length;
        int latOff = dtOff + dtBytes.length;
        int lngOff = latOff + 24;

        // IFD0
        writeU16(tiff, 4, littleEndian);
        writeEntry(tiff, 0x010F, 2, makeBytes.length, makeBytes.length <= 4 ? packInline(makeBytes, littleEndian) : makeOff, littleEndian);
        writeEntry(tiff, 0x0110, 2, modelBytes.length, modelBytes.length <= 4 ? packInline(modelBytes, littleEndian) : modelOff, littleEndian);
        writeEntry(tiff, 0x8769, 4, 1, exifIfdOffset, littleEndian);
        writeEntry(tiff, 0x8825, 4, 1, gpsIfdOffset, littleEndian);
        writeU32(tiff, 0, littleEndian);

        // ExifIFD
        writeU16(tiff, 1, littleEndian);
        writeEntry(tiff, 0x9003, 2, dtBytes.length, dtOff, littleEndian);
        writeU32(tiff, 0, littleEndian);

        // GPSIFD
        byte[] latRef = ((lat < 0 ? "S" : "N") + "\0").getBytes(StandardCharsets.US_ASCII);
        byte[] lngRef = ((lng < 0 ? "W" : "E") + "\0").getBytes(StandardCharsets.US_ASCII);
        writeU16(tiff, 4, littleEndian);
        writeEntry(tiff, 0x0001, 2, 2, packInline(latRef, littleEndian), littleEndian);
        writeEntry(tiff, 0x0002, 5, 3, latOff, littleEndian);
        writeEntry(tiff, 0x0003, 2, 2, packInline(lngRef, littleEndian), littleEndian);
        writeEntry(tiff, 0x0004, 5, 3, lngOff, littleEndian);
        writeU32(tiff, 0, littleEndian);

        // Data block
        tiff.write(makeBytes, 0, makeBytes.length);
        tiff.write(modelBytes, 0, modelBytes.length);
        tiff.write(dtBytes, 0, dtBytes.length);
        writeDms(tiff, Math.abs(lat), littleEndian);
        writeDms(tiff, Math.abs(lng), littleEndian);

        byte[] tiffBytes = tiff.toByteArray();
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        jpeg.write(0xFF);
        jpeg.write(0xD8); // SOI
        jpeg.write(0xFF);
        jpeg.write(0xE1); // APP1
        int segLen = 2 + 6 + tiffBytes.length;
        jpeg.write((segLen >> 8) & 0xFF);
        jpeg.write(segLen & 0xFF);
        jpeg.write('E');
        jpeg.write('x');
        jpeg.write('i');
        jpeg.write('f');
        jpeg.write(0);
        jpeg.write(0);
        jpeg.write(tiffBytes, 0, tiffBytes.length);
        jpeg.write(0xFF);
        jpeg.write(0xD9); // EOI
        return jpeg.toByteArray();
    }

    private static void writeDms(ByteArrayOutputStream out, double decimalDeg, boolean le) {
        int deg = (int) Math.floor(decimalDeg);
        double remMin = (decimalDeg - deg) * 60.0;
        int min = (int) Math.floor(remMin);
        long secScaled = Math.round((remMin - min) * 60.0 * 1000.0);
        writeU32(out, deg, le);
        writeU32(out, 1, le);
        writeU32(out, min, le);
        writeU32(out, 1, le);
        writeU32(out, secScaled, le);
        writeU32(out, 1000, le);
    }

    private static long packInline(byte[] b, boolean le) {
        byte[] padded = new byte[4];
        System.arraycopy(b, 0, padded, 0, Math.min(4, b.length));
        if (le) {
            return (padded[0] & 0xFFL)
                    | ((padded[1] & 0xFFL) << 8)
                    | ((padded[2] & 0xFFL) << 16)
                    | ((padded[3] & 0xFFL) << 24);
        }
        return ((padded[0] & 0xFFL) << 24)
                | ((padded[1] & 0xFFL) << 16)
                | ((padded[2] & 0xFFL) << 8)
                | (padded[3] & 0xFFL);
    }

    private static void writeEntry(ByteArrayOutputStream out, int tag, int type, long count, long val, boolean le) {
        writeU16(out, tag, le);
        writeU16(out, type, le);
        writeU32(out, count, le);
        writeU32(out, val, le);
    }

    private static void writeU16(ByteArrayOutputStream out, int val, boolean le) {
        if (le) {
            out.write(val & 0xFF);
            out.write((val >> 8) & 0xFF);
        } else {
            out.write((val >> 8) & 0xFF);
            out.write(val & 0xFF);
        }
    }

    private static void writeU32(ByteArrayOutputStream out, long val, boolean le) {
        if (le) {
            out.write((int) (val & 0xFF));
            out.write((int) ((val >> 8) & 0xFF));
            out.write((int) ((val >> 16) & 0xFF));
            out.write((int) ((val >> 24) & 0xFF));
        } else {
            out.write((int) ((val >> 24) & 0xFF));
            out.write((int) ((val >> 16) & 0xFF));
            out.write((int) ((val >> 8) & 0xFF));
            out.write((int) (val & 0xFF));
        }
    }
}
