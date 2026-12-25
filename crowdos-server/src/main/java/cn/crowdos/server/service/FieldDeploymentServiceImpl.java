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

import cn.crowdos.server.config.CrowdOSAuthProperties;
import cn.crowdos.server.model.AllTrajectoriesResponse;
import cn.crowdos.server.model.AuthStatusResponse;
import cn.crowdos.server.model.LanAddressInfo;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.MediaUploadRequest;
import cn.crowdos.server.model.NetworkInfoResponse;
import cn.crowdos.server.model.ParticipantTrajectoryResponse;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.TrajectoryPoint;
import cn.crowdos.server.model.TrajectoryPointRequest;
import cn.crowdos.server.model.TrajectoryReportResponse;
import cn.crowdos.server.model.UpdateParticipantRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Thread-safe {@link FieldDeploymentService} implementation providing LAN IPv4 onboarding
 * discovery, field passcode status verification, multimodal photo validation/storage, and
 * continuous GPS/simulated trajectory recording with JSON/H2/MEMORY backing.
 */
@Service
public class FieldDeploymentServiceImpl implements FieldDeploymentService {

    public static final int MAX_MEDIA_BYTES = 512 * 1024;
    public static final int MAX_TRAJECTORY_POINTS_PER_PARTICIPANT = 200;
    public static final int DEFAULT_MEDIA_LIST_LIMIT = 50;

    private static final Logger LOGGER = LoggerFactory.getLogger(FieldDeploymentServiceImpl.class);

    private static final Set<String> ALLOWED_IMAGE_MIMES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("image/jpeg", "image/png", "image/webp"))
    );

    private static final List<String> VIRTUAL_ADAPTER_KEYWORDS = Collections.unmodifiableList(Arrays.asList(
            "vethernet", "hyper-v", "docker", "vmnet", "vmware", "virtualbox", "vbox",
            "wsl", "tailscale", "zerotier", "loopback", "utun", "tun", "tap",
            "br-", "veth", "hamachi", "wireguard", "nordlynx", "clash", "mihomo"
    ));

    private static final List<String> PHYSICAL_LAN_KEYWORDS = Collections.unmodifiableList(Arrays.asList(
            "wi-fi", "wifi", "wlan", "wireless", "en0", "eth", "ethernet"
    ));

    // NWPU campus canvas bounds matching static/js/console.js
    private static final double CHANGAN_LAT_MIN = 34.025;
    private static final double CHANGAN_LAT_MAX = 34.039;
    private static final double CHANGAN_LNG_MIN = 108.756;
    private static final double CHANGAN_LNG_MAX = 108.774;

    private static final double YOUYI_LAT_MIN = 34.238;
    private static final double YOUYI_LAT_MAX = 34.248;
    private static final double YOUYI_LNG_MIN = 108.906;
    private static final double YOUYI_LNG_MAX = 108.918;

    private final ObjectProvider<LiveCrowdService> liveCrowdServiceProvider;
    private final RuntimeStateStore stateStore;
    private final SseEventHub sseEventHub;
    private final CrowdOSAuthProperties authProperties;
    private final Environment environment;

    private final Object fieldLock = new Object();
    private final Map<String, MediaItemView> mediaById = new LinkedHashMap<>();
    private final Map<String, List<TrajectoryPoint>> trajectoriesByParticipant = new LinkedHashMap<>();

    @Autowired
    public FieldDeploymentServiceImpl(
            ObjectProvider<LiveCrowdService> liveCrowdServiceProvider,
            RuntimeStateStore stateStore,
            SseEventHub sseEventHub,
            ObjectProvider<CrowdOSAuthProperties> authPropertiesProvider,
            Environment environment) {
        this.liveCrowdServiceProvider = liveCrowdServiceProvider;
        this.stateStore = stateStore != null ? stateStore : new RuntimeStateStore((java.nio.file.Path) null);
        this.sseEventHub = sseEventHub != null ? sseEventHub : new SseEventHubImpl();
        CrowdOSAuthProperties resolvedAuth = authPropertiesProvider == null
                ? null
                : authPropertiesProvider.getIfAvailable();
        this.authProperties = resolvedAuth != null ? resolvedAuth : new CrowdOSAuthProperties();
        this.environment = environment;
    }

    @Override
    public NetworkInfoResponse getNetworkInfo(String requestScheme, String requestHost, int requestPort) {
        boolean sslConfigEnabled = environment != null
                && "true".equalsIgnoreCase(environment.getProperty("server.ssl.enabled", "false"));
        boolean httpsEnabled = "https".equalsIgnoreCase(requestScheme) || sslConfigEnabled;
        String scheme = (requestScheme != null && !requestScheme.trim().isEmpty())
                ? requestScheme.trim().toLowerCase(Locale.ROOT)
                : (httpsEnabled ? "https" : "http");
        if (httpsEnabled && !"https".equals(scheme)) {
            scheme = "https";
        }
        int port = resolvePort(requestPort, httpsEnabled);

        List<LanCandidate> candidates = discoverLanCandidates(requestHost);
        List<LanAddressInfo> lanAddresses = new ArrayList<>();
        if (candidates.isEmpty()) {
            lanAddresses.add(new LanAddressInfo(
                    "lo",
                    "Loopback (localhost)",
                    "127.0.0.1",
                    true,
                    buildUrl(scheme, "127.0.0.1", port, "/worker"),
                    buildUrl(scheme, "127.0.0.1", port, "/")
            ));
        } else {
            for (int i = 0; i < candidates.size(); i++) {
                LanCandidate c = candidates.get(i);
                lanAddresses.add(new LanAddressInfo(
                        c.interfaceName,
                        c.displayName,
                        c.ip,
                        i == 0,
                        buildUrl(scheme, c.ip, port, "/worker"),
                        buildUrl(scheme, c.ip, port, "/")
                ));
            }
        }

        LanAddressInfo primary = lanAddresses.get(0);
        NetworkInfoResponse response = new NetworkInfoResponse();
        response.setScheme(scheme);
        response.setPort(port);
        response.setHttpsEnabled(httpsEnabled);
        response.setAuthEnabled(authProperties.isEnabled());
        response.setPrimaryIp(primary.getIp());
        response.setLanAddresses(lanAddresses);
        response.setRecommendedWorkerUrl(primary.getWorkerUrl());
        response.setRecommendedConsoleUrl(primary.getConsoleUrl());
        response.setLocalhostWorkerUrl(buildUrl(scheme, "127.0.0.1", port, "/worker"));
        return response;
    }

    @Override
    public AuthStatusResponse getAuthStatus(String providedPasscode) {
        boolean enabled = authProperties.isEnabled();
        String trimmed = providedPasscode == null ? null : providedPasscode.trim();
        boolean authenticated = authProperties.matches(trimmed);
        return new AuthStatusResponse(
                enabled,
                authenticated,
                authProperties.getHeaderName(),
                authProperties.getQueryParamName()
        );
    }

    @Override
    public MediaItemView uploadMedia(MediaUploadRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("MediaUploadRequest must not be null");
        }
        String rawData = request.getDataBase64();
        if (rawData == null || rawData.trim().isEmpty()) {
            throw new IllegalArgumentException("dataBase64 must not be null or blank");
        }

        String trimmedData = rawData.trim();
        String inferredMime = null;
        String base64Body = trimmedData;
        if (trimmedData.regionMatches(true, 0, "data:", 0, 5)) {
            int commaIdx = trimmedData.indexOf(',');
            if (commaIdx < 0) {
                throw new IllegalArgumentException("Malformed data URI in dataBase64");
            }
            String header = trimmedData.substring(5, commaIdx);
            int semiIdx = header.indexOf(';');
            inferredMime = (semiIdx >= 0 ? header.substring(0, semiIdx) : header).trim();
            base64Body = trimmedData.substring(commaIdx + 1);
        }

        String rawContentType = (request.getContentType() != null && !request.getContentType().trim().isEmpty())
                ? request.getContentType()
                : inferredMime;
        String contentType = normalizeAndValidateContentType(rawContentType);

        String cleanedBase64 = stripWhitespace(base64Body);
        if (cleanedBase64.isEmpty()) {
            throw new IllegalArgumentException("Base64 image payload must not be empty");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(cleanedBase64);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid Base64 image payload: " + ex.getMessage());
        }

        if (decoded.length < 1) {
            throw new IllegalArgumentException("Uploaded media payload must not be empty");
        }
        if (decoded.length > MAX_MEDIA_BYTES) {
            throw new IllegalArgumentException(
                    "Uploaded media size (" + decoded.length + " bytes) exceeds maximum allowed limit of "
                            + MAX_MEDIA_BYTES + " bytes (512 KB)"
            );
        }

        String mediaId = "M-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        String ext = extensionForContentType(contentType);
        String fileName = sanitizeFileName(request.getFileName(), mediaId + ext);
        String taskId = trimToNull(request.getTaskId());
        String participantId = trimToNull(request.getParticipantId());
        String caption = sanitizeCaption(request.getCaption());
        Integer width = normalizePositiveDimension(request.getWidth());
        Integer height = normalizePositiveDimension(request.getHeight());
        long now = System.currentTimeMillis();

        ImageAntiCheatAnalyzer.ImageForensics forensics = ImageAntiCheatAnalyzer.analyze(decoded);
        Long effectiveTakenAt = forensics.getExifTakenAt();
        Double effectiveExifLat = forensics.getExifLat();
        Double effectiveExifLng = forensics.getExifLng();
        String effectiveDevice = forensics.getExifDevice();
        String effectiveSource = forensics.getExifSource();

        if (effectiveTakenAt == null && request.getClientTakenAt() != null
                && request.getClientTakenAt().longValue() > 0L) {
            effectiveTakenAt = request.getClientTakenAt();
            if (ImageAntiCheatAnalyzer.EXIF_SOURCE_NONE.equals(effectiveSource)) {
                effectiveSource = (request.getClientExifSource() != null && !request.getClientExifSource().trim().isEmpty())
                        ? request.getClientExifSource().trim()
                        : ImageAntiCheatAnalyzer.EXIF_SOURCE_CLIENT_META;
            }
        }
        if ((effectiveExifLat == null || effectiveExifLng == null)
                && GeoUtils.isValidLatLng(request.getClientGpsLat(), request.getClientGpsLng())) {
            effectiveExifLat = Double.valueOf(GeoUtils.round6(request.getClientGpsLat().doubleValue()));
            effectiveExifLng = Double.valueOf(GeoUtils.round6(request.getClientGpsLng().doubleValue()));
            if (ImageAntiCheatAnalyzer.EXIF_SOURCE_NONE.equals(effectiveSource)) {
                effectiveSource = ImageAntiCheatAnalyzer.EXIF_SOURCE_BROWSER_GPS_ONLY;
            }
        }
        if (effectiveDevice == null && request.getClientDevice() != null && !request.getClientDevice().trim().isEmpty()) {
            effectiveDevice = request.getClientDevice().trim();
        }

        Optional<MediaItemView> duplicateMatch = stateStore.findFirstMediaBySha256(forensics.getSha256(), mediaId);

        MediaItemView item = new MediaItemView();
        item.setId(mediaId);
        item.setTaskId(taskId);
        item.setParticipantId(participantId);
        item.setFileName(fileName);
        item.setContentType(contentType);
        item.setSizeBytes(decoded.length);
        item.setWidth(width);
        item.setHeight(height);
        item.setCaption(caption);
        item.setCreatedAt(now);
        item.setUrl("/api/v1/media/" + mediaId);
        item.setSha256(forensics.getSha256());
        item.setExifTakenAt(effectiveTakenAt);
        item.setExifLat(effectiveExifLat);
        item.setExifLng(effectiveExifLng);
        item.setExifDevice(effectiveDevice);
        item.setExifSource(effectiveSource);
        if (duplicateMatch.isPresent()) {
            item.setDuplicateOfMediaId(duplicateMatch.get().getId());
            item.setDuplicateOfTaskId(duplicateMatch.get().getTaskId());
        }

        stateStore.saveMediaBytes(item, decoded);

        synchronized (fieldLock) {
            mediaById.put(mediaId, new MediaItemView(item));
        }

        persistLiveStateIfPresent();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("mediaId", item.getId());
        data.put("taskId", item.getTaskId());
        data.put("participantId", item.getParticipantId());
        data.put("contentType", item.getContentType());
        data.put("sizeBytes", Long.valueOf(item.getSizeBytes()));
        data.put("url", item.getUrl());
        data.put("caption", item.getCaption());
        sseEventHub.publish(LiveCrowdServiceImpl.buildEvent(
                "MEDIA_UPLOADED",
                "Uploaded media " + item.getId() + " (" + item.getContentType()
                        + ", " + item.getSizeBytes() + " B)",
                data
        ));

        return new MediaItemView(item);
    }

    @Override
    public List<MediaItemView> listMedia(String taskId, String participantId, int limit) {
        String filterTaskId = trimToNull(taskId);
        String filterParticipantId = trimToNull(participantId);
        int effectiveLimit = limit <= 0 ? DEFAULT_MEDIA_LIST_LIMIT : Math.min(limit, 500);

        List<MediaItemView> matched = new ArrayList<>();
        synchronized (fieldLock) {
            for (MediaItemView item : mediaById.values()) {
                if (filterTaskId != null && !filterTaskId.equals(item.getTaskId())) {
                    continue;
                }
                if (filterParticipantId != null && !filterParticipantId.equals(item.getParticipantId())) {
                    continue;
                }
                matched.add(new MediaItemView(item));
            }
        }

        Collections.sort(matched, new Comparator<MediaItemView>() {
            @Override
            public int compare(MediaItemView a, MediaItemView b) {
                int cmp = Long.compare(b.getCreatedAt(), a.getCreatedAt());
                if (cmp != 0) {
                    return cmp;
                }
                String idA = a.getId() == null ? "" : a.getId();
                String idB = b.getId() == null ? "" : b.getId();
                return idB.compareTo(idA);
            }
        });

        if (matched.size() > effectiveLimit) {
            return new ArrayList<>(matched.subList(0, effectiveLimit));
        }
        return matched;
    }

    @Override
    public StoredMediaPayload loadMedia(String mediaId) {
        String normalizedId = trimToNull(mediaId);
        if (normalizedId == null) {
            throw new NoSuchElementException("Media not found: " + mediaId);
        }

        MediaItemView meta;
        synchronized (fieldLock) {
            MediaItemView cached = mediaById.get(normalizedId);
            meta = cached == null ? null : new MediaItemView(cached);
        }

        if (meta == null) {
            Optional<StoredMediaPayload> fromDb = stateStore.loadMediaFromDb(normalizedId);
            if (fromDb.isPresent()) {
                MediaItemView loadedMeta = fromDb.get().getMetadata();
                if (loadedMeta != null
                        && (loadedMeta.getCampaignId() == null || loadedMeta.getCampaignId().trim().isEmpty())) {
                    synchronized (fieldLock) {
                        mediaById.put(normalizedId, new MediaItemView(loadedMeta));
                    }
                }
                return fromDb.get();
            }
            throw new NoSuchElementException("Media not found: " + normalizedId);
        }

        Optional<byte[]> bytesOpt = stateStore.loadMediaBytes(normalizedId);
        if (!bytesOpt.isPresent()) {
            throw new NoSuchElementException("Media payload not found: " + normalizedId);
        }
        return new StoredMediaPayload(meta, bytesOpt.get());
    }

    @Override
    public MediaItemView attachMediaToTask(String mediaId, String taskId, String participantId) {
        String normalizedId = trimToNull(mediaId);
        if (normalizedId == null) {
            throw new NoSuchElementException("Media not found: " + mediaId);
        }
        String normalizedTaskId = trimToNull(taskId);
        String normalizedParticipantId = trimToNull(participantId);

        MediaItemView updatedCopy;
        synchronized (fieldLock) {
            MediaItemView existing = mediaById.get(normalizedId);
            if (existing == null) {
                throw new NoSuchElementException("Media not found: " + normalizedId);
            }
            if (normalizedTaskId != null) {
                existing.setTaskId(normalizedTaskId);
            }
            if (normalizedParticipantId != null) {
                existing.setParticipantId(normalizedParticipantId);
            }
            updatedCopy = new MediaItemView(existing);
        }

        stateStore.updateMediaLink(
                updatedCopy.getId(),
                updatedCopy.getTaskId(),
                updatedCopy.getParticipantId()
        );
        return updatedCopy;
    }

    @Override
    public List<MediaItemView> getMediaForTask(String taskId) {
        String normalizedTaskId = trimToNull(taskId);
        if (normalizedTaskId == null) {
            return Collections.emptyList();
        }
        List<MediaItemView> matched = new ArrayList<>();
        synchronized (fieldLock) {
            for (MediaItemView item : mediaById.values()) {
                if (normalizedTaskId.equals(item.getTaskId())) {
                    matched.add(new MediaItemView(item));
                }
            }
        }
        Collections.sort(matched, new Comparator<MediaItemView>() {
            @Override
            public int compare(MediaItemView a, MediaItemView b) {
                int cmp = Long.compare(b.getCreatedAt(), a.getCreatedAt());
                if (cmp != 0) {
                    return cmp;
                }
                String idA = a.getId() == null ? "" : a.getId();
                String idB = b.getId() == null ? "" : b.getId();
                return idB.compareTo(idA);
            }
        });
        return matched;
    }

    @Override
    public TrajectoryReportResponse recordTrajectory(String participantId, TrajectoryPointRequest request) {
        String normalizedPid = trimToNull(participantId);
        if (normalizedPid == null) {
            throw new NoSuchElementException("Participant not found: " + participantId);
        }
        if (request == null) {
            throw new IllegalArgumentException("TrajectoryPointRequest must not be null");
        }

        LiveCrowdService liveService = requireLiveService();
        LiveParticipantView participant = liveService.getParticipant(normalizedPid);

        validateOptionalFinite(request.getAccuracy(), "accuracy");
        validateOptionalFinite(request.getSpeed(), "speed");

        double resolvedX;
        double resolvedY;
        if (request.getX() != null && request.getY() != null) {
            validateFinite(request.getX().doubleValue(), "x");
            validateFinite(request.getY().doubleValue(), "y");
            resolvedX = request.getX().doubleValue();
            resolvedY = request.getY().doubleValue();
        } else if (request.getLat() != null && request.getLng() != null) {
            double lat = request.getLat().doubleValue();
            double lng = request.getLng().doubleValue();
            validateFinite(lat, "lat");
            validateFinite(lng, "lng");
            if (lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) {
                throw new IllegalArgumentException("GPS coordinates out of valid range: lat=" + lat + ", lng=" + lng);
            }
            double[] mapped = mapGpsToCanvas(participant.getId(), lat, lng);
            resolvedX = mapped[0];
            resolvedY = mapped[1];
        } else {
            throw new IllegalArgumentException("Trajectory point must provide either (x, y) or (lat, lng)");
        }

        String source = (request.getSource() == null || request.getSource().trim().isEmpty())
                ? "GPS"
                : request.getSource().trim().toUpperCase(Locale.ROOT);
        long timestamp = (request.getTimestamp() != null && request.getTimestamp().longValue() > 0L)
                ? request.getTimestamp().longValue()
                : System.currentTimeMillis();

        TrajectoryPoint point = new TrajectoryPoint(
                participant.getId(),
                LiveCrowdServiceImpl.round4(resolvedX),
                LiveCrowdServiceImpl.round4(resolvedY),
                request.getLat(),
                request.getLng(),
                request.getAccuracy(),
                request.getSpeed(),
                source,
                timestamp
        );

        int totalPoints;
        synchronized (fieldLock) {
            totalPoints = appendPointLocked(participant.getId(), point);
        }

        stateStore.appendTrajectoryToDb(point);

        boolean shouldUpdateLocation = request.getUpdateLocation() == null
                || request.getUpdateLocation().booleanValue();
        if (shouldUpdateLocation) {
            UpdateParticipantRequest upd = new UpdateParticipantRequest();
            upd.setX(Double.valueOf(point.getX()));
            upd.setY(Double.valueOf(point.getY()));
            if (GeoUtils.isValidLatLng(point.getLat(), point.getLng())) {
                upd.setLatitude(point.getLat());
                upd.setLongitude(point.getLng());
                upd.setLocationAccuracyMeters(point.getAccuracy());
            }
            participant = liveService.updateParticipant(participant.getId(), upd);
        } else {
            persistLiveStateIfPresent();
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("participantId", participant.getId());
        data.put("x", Double.valueOf(point.getX()));
        data.put("y", Double.valueOf(point.getY()));
        data.put("lat", point.getLat());
        data.put("lng", point.getLng());
        data.put("source", point.getSource());
        data.put("pointCount", Integer.valueOf(totalPoints));
        data.put("timestamp", Long.valueOf(point.getTimestamp()));
        sseEventHub.publish(LiveCrowdServiceImpl.buildEvent(
                "TRAJECTORY_UPDATED",
                "Recorded " + point.getSource() + " trajectory point for " + participant.getId()
                        + " (" + point.getX() + ", " + point.getY() + ")",
                data
        ));

        return new TrajectoryReportResponse(
                participant.getId(),
                copyTrajectoryPoint(point),
                totalPoints,
                participant
        );
    }

    @Override
    public void recordInternalTrajectoryPoint(
            String participantId,
            double x,
            double y,
            Double speed,
            String source) {
        String normalizedPid = trimToNull(participantId);
        if (normalizedPid == null || !Double.isFinite(x) || !Double.isFinite(y)) {
            return;
        }
        String normalizedSource = (source == null || source.trim().isEmpty())
                ? "HYBRID_STEP"
                : source.trim().toUpperCase(Locale.ROOT);
        Double safeSpeed = (speed != null && Double.isFinite(speed.doubleValue())) ? speed : null;

        TrajectoryPoint point = new TrajectoryPoint(
                normalizedPid,
                LiveCrowdServiceImpl.round4(x),
                LiveCrowdServiceImpl.round4(y),
                null,
                null,
                null,
                safeSpeed,
                normalizedSource,
                System.currentTimeMillis()
        );

        synchronized (fieldLock) {
            appendPointLocked(normalizedPid, point);
        }
        stateStore.appendTrajectoryToDb(point);
    }

    @Override
    public ParticipantTrajectoryResponse getParticipantTrajectory(String participantId, int limit) {
        String normalizedPid = trimToNull(participantId);
        if (normalizedPid == null) {
            throw new NoSuchElementException("Participant not found: " + participantId);
        }
        LiveParticipantView participant = requireLiveService().getParticipant(normalizedPid);
        int effectiveLimit = normalizeTrajectoryLimit(limit);

        List<TrajectoryPoint> points;
        synchronized (fieldLock) {
            points = copyTailPoints(trajectoriesByParticipant.get(participant.getId()), effectiveLimit);
        }

        ParticipantTrajectoryResponse response = new ParticipantTrajectoryResponse();
        response.setParticipantId(participant.getId());
        response.setParticipantName(participant.getName());
        response.setNodeType(participant.getNodeType());
        response.setKind(participant.getKind());
        response.setPointCount(points.size());
        response.setPoints(points);
        return response;
    }

    @Override
    public AllTrajectoriesResponse getAllTrajectories(int limitPerParticipant) {
        int effectiveLimit = normalizeTrajectoryLimit(limitPerParticipant);

        Map<String, LiveParticipantView> participantIndex = new LinkedHashMap<>();
        LiveCrowdService liveService = liveCrowdServiceProvider == null
                ? null
                : liveCrowdServiceProvider.getIfAvailable();
        if (liveService != null) {
            for (LiveParticipantView p : liveService.listParticipants()) {
                participantIndex.put(p.getId(), p);
            }
        }

        List<ParticipantTrajectoryResponse> resultList = new ArrayList<>();
        int totalPoints = 0;

        synchronized (fieldLock) {
            for (Map.Entry<String, List<TrajectoryPoint>> entry : trajectoriesByParticipant.entrySet()) {
                List<TrajectoryPoint> tail = copyTailPoints(entry.getValue(), effectiveLimit);
                if (tail.isEmpty()) {
                    continue;
                }
                String pid = entry.getKey();
                LiveParticipantView pView = participantIndex.get(pid);
                ParticipantTrajectoryResponse ptr = new ParticipantTrajectoryResponse();
                ptr.setParticipantId(pid);
                ptr.setParticipantName(pView != null ? pView.getName() : pid);
                ptr.setNodeType(pView != null ? pView.getNodeType() : "HUMAN");
                ptr.setKind(pView != null ? pView.getKind() : "HUMAN");
                ptr.setPointCount(tail.size());
                ptr.setPoints(tail);
                resultList.add(ptr);
                totalPoints += tail.size();
            }
        }

        AllTrajectoriesResponse response = new AllTrajectoriesResponse();
        response.setTotalParticipantsWithTrajectories(resultList.size());
        response.setTotalPoints(totalPoints);
        response.setTrajectories(resultList);
        return response;
    }

    @Override
    public void clearAllFieldData() {
        synchronized (fieldLock) {
            mediaById.clear();
            trajectoriesByParticipant.clear();
        }
        stateStore.clearFieldStorage();
    }

    @Override
    public void clearParticipantTrajectory(String participantId) {
        String normalizedPid = trimToNull(participantId);
        if (normalizedPid == null) {
            return;
        }
        synchronized (fieldLock) {
            trajectoriesByParticipant.remove(normalizedPid);
        }
        stateStore.deleteParticipantTrajectoryFromDb(normalizedPid);
    }

    @Override
    public void restoreFieldData(
            List<MediaItemView> mediaItems,
            Map<String, List<TrajectoryPoint>> trajectories) {
        synchronized (fieldLock) {
            mediaById.clear();
            if (mediaItems != null) {
                for (MediaItemView item : mediaItems) {
                    if (item == null || item.getId() == null || item.getId().trim().isEmpty()) {
                        continue;
                    }
                    MediaItemView copy = new MediaItemView(item);
                    copy.setId(item.getId().trim());
                    if (copy.getUrl() == null || copy.getUrl().trim().isEmpty()) {
                        copy.setUrl("/api/v1/media/" + copy.getId());
                    }
                    mediaById.put(copy.getId(), copy);
                }
            }

            trajectoriesByParticipant.clear();
            if (trajectories != null) {
                for (Map.Entry<String, List<TrajectoryPoint>> entry : trajectories.entrySet()) {
                    String pid = trimToNull(entry.getKey());
                    List<TrajectoryPoint> pts = entry.getValue();
                    if (pid == null || pts == null || pts.isEmpty()) {
                        continue;
                    }
                    List<TrajectoryPoint> clean = new ArrayList<>(Math.min(pts.size(), MAX_TRAJECTORY_POINTS_PER_PARTICIPANT));
                    int start = Math.max(0, pts.size() - MAX_TRAJECTORY_POINTS_PER_PARTICIPANT);
                    for (int i = start; i < pts.size(); i++) {
                        TrajectoryPoint pt = pts.get(i);
                        if (pt != null) {
                            TrajectoryPoint copy = copyTrajectoryPoint(pt);
                            copy.setParticipantId(pid);
                            clean.add(copy);
                        }
                    }
                    if (!clean.isEmpty()) {
                        trajectoriesByParticipant.put(pid, clean);
                    }
                }
            }
        }
    }

    @Override
    public List<MediaItemView> snapshotMediaMetadata() {
        synchronized (fieldLock) {
            List<MediaItemView> result = new ArrayList<>(mediaById.size());
            for (MediaItemView item : mediaById.values()) {
                result.add(new MediaItemView(item));
            }
            return result;
        }
    }

    @Override
    public Map<String, List<TrajectoryPoint>> snapshotTrajectories() {
        synchronized (fieldLock) {
            Map<String, List<TrajectoryPoint>> result = new LinkedHashMap<>();
            for (Map.Entry<String, List<TrajectoryPoint>> entry : trajectoriesByParticipant.entrySet()) {
                List<TrajectoryPoint> copies = copyTailPoints(entry.getValue(), MAX_TRAJECTORY_POINTS_PER_PARTICIPANT);
                if (!copies.isEmpty()) {
                    result.put(entry.getKey(), copies);
                }
            }
            return result;
        }
    }

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    private LiveCrowdService requireLiveService() {
        LiveCrowdService service = liveCrowdServiceProvider == null
                ? null
                : liveCrowdServiceProvider.getIfAvailable();
        if (service == null) {
            throw new IllegalStateException("LiveCrowdService is not available");
        }
        return service;
    }

    private void persistLiveStateIfPresent() {
        LiveCrowdService service = liveCrowdServiceProvider == null
                ? null
                : liveCrowdServiceProvider.getIfAvailable();
        if (service instanceof LiveCrowdServiceImpl) {
            ((LiveCrowdServiceImpl) service).persistCurrentState();
        }
    }

    private int appendPointLocked(String participantId, TrajectoryPoint point) {
        List<TrajectoryPoint> list = trajectoriesByParticipant.get(participantId);
        if (list == null) {
            list = new ArrayList<>();
            trajectoriesByParticipant.put(participantId, list);
        }
        list.add(point);
        while (list.size() > MAX_TRAJECTORY_POINTS_PER_PARTICIPANT) {
            list.remove(0);
        }
        return list.size();
    }

    static double[] mapGpsToCampusCanvas(double lat, double lng) {
        if (lat >= 33.95 && lat <= 34.15 && lng >= 108.65 && lng <= 108.85) {
            double wx = ((lng - CHANGAN_LNG_MIN) / (CHANGAN_LNG_MAX - CHANGAN_LNG_MIN)) * 100.0;
            double wy = ((lat - CHANGAN_LAT_MIN) / (CHANGAN_LAT_MAX - CHANGAN_LAT_MIN)) * 100.0;
            return new double[]{clampCanvas(wx), clampCanvas(wy)};
        }
        if (lat > 34.15 && lat <= 34.35 && lng >= 108.85 && lng <= 109.00) {
            double wx = ((lng - YOUYI_LNG_MIN) / (YOUYI_LNG_MAX - YOUYI_LNG_MIN)) * 100.0;
            double wy = ((lat - YOUYI_LAT_MIN) / (YOUYI_LAT_MAX - YOUYI_LAT_MIN)) * 100.0;
            return new double[]{clampCanvas(wx), clampCanvas(wy)};
        }
        return null;
    }

    private double[] mapGpsToCanvas(String participantId, double lat, double lng) {
        double[] campusMapped = mapGpsToCampusCanvas(lat, lng);
        if (campusMapped != null) {
            return campusMapped;
        }

        // Outside NWPU campus bounds: anchor deterministically to the participant's first GPS sample
        double anchorLat = lat;
        double anchorLng = lng;
        synchronized (fieldLock) {
            List<TrajectoryPoint> history = trajectoriesByParticipant.get(participantId);
            if (history != null) {
                for (TrajectoryPoint existing : history) {
                    if (existing.getLat() != null && existing.getLng() != null) {
                        anchorLat = existing.getLat().doubleValue();
                        anchorLng = existing.getLng().doubleValue();
                        break;
                    }
                }
            }
        }
        double latSpan = CHANGAN_LAT_MAX - CHANGAN_LAT_MIN;
        double lngSpan = CHANGAN_LNG_MAX - CHANGAN_LNG_MIN;
        double wx = 50.0 + ((lng - anchorLng) / lngSpan) * 100.0;
        double wy = 50.0 + ((lat - anchorLat) / latSpan) * 100.0;
        return new double[]{clampCanvas(wx), clampCanvas(wy)};
    }

    private static double clampCanvas(double value) {
        if (!Double.isFinite(value)) {
            return 50.0;
        }
        return Math.max(0.0, Math.min(100.0, value));
    }

    private int resolvePort(int requestPort, boolean httpsEnabled) {
        if (requestPort > 0) {
            return requestPort;
        }
        if (environment != null) {
            String[] keys = new String[]{"local.server.port", "server.port"};
            for (String key : keys) {
                String raw = environment.getProperty(key);
                if (raw != null && !raw.trim().isEmpty()) {
                    try {
                        int parsed = Integer.parseInt(raw.trim());
                        if (parsed > 0) {
                            return parsed;
                        }
                    } catch (NumberFormatException ignored) {
                        // Fall through
                    }
                }
            }
        }
        return httpsEnabled ? 8443 : 8080;
    }

    private List<LanCandidate> discoverLanCandidates(String requestHost) {
        Map<String, LanCandidate> byIp = new LinkedHashMap<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface iface = interfaces.nextElement();
                try {
                    if (!iface.isUp() || iface.isLoopback()) {
                        continue;
                    }
                } catch (SocketException ignored) {
                    continue;
                }

                String ifaceName = iface.getName() == null ? "" : iface.getName();
                String displayName = iface.getDisplayName() == null ? ifaceName : iface.getDisplayName();
                boolean isVirtual = isVirtualInterface(iface, ifaceName, displayName);
                boolean isPhysical = !isVirtual && isPhysicalLanInterface(ifaceName, displayName);

                Enumeration<InetAddress> addresses = iface.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress addr = addresses.nextElement();
                    if (!(addr instanceof Inet4Address)) {
                        continue;
                    }
                    if (addr.isLoopbackAddress()
                            || addr.isLinkLocalAddress()
                            || addr.isAnyLocalAddress()
                            || addr.isMulticastAddress()) {
                        continue;
                    }
                    String ip = addr.getHostAddress();
                    if (ip == null || ip.trim().isEmpty() || byIp.containsKey(ip)) {
                        continue;
                    }
                    int score = scoreCandidate(ip, isVirtual, isPhysical, requestHost);
                    byIp.put(ip, new LanCandidate(ifaceName, displayName, ip, score));
                }
            }
        } catch (SocketException ex) {
            LOGGER.warn("Failed to enumerate network interfaces: {}", ex.getMessage());
        }

        List<LanCandidate> sorted = new ArrayList<>(byIp.values());
        Collections.sort(sorted, new Comparator<LanCandidate>() {
            @Override
            public int compare(LanCandidate a, LanCandidate b) {
                int cmp = Integer.compare(b.score, a.score);
                if (cmp != 0) {
                    return cmp;
                }
                return a.ip.compareTo(b.ip);
            }
        });
        return sorted;
    }

    private static boolean isVirtualInterface(NetworkInterface iface, String name, String displayName) {
        if (iface.isVirtual()) {
            return true;
        }
        try {
            if (iface.isPointToPoint()) {
                return true;
            }
        } catch (SocketException ignored) {
            // Ignore
        }
        String combined = (name + " " + displayName).toLowerCase(Locale.ROOT);
        for (String keyword : VIRTUAL_ADAPTER_KEYWORDS) {
            if (combined.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPhysicalLanInterface(String name, String displayName) {
        String combined = (name + " " + displayName).toLowerCase(Locale.ROOT);
        for (String keyword : PHYSICAL_LAN_KEYWORDS) {
            if (combined.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private static int scoreCandidate(String ip, boolean isVirtual, boolean isPhysical, String requestHost) {
        int score = 0;
        if (isVirtual) {
            score -= 100;
        } else if (isPhysical) {
            score += 20;
        }

        if (ip.startsWith("192.168.")) {
            score += 60;
        } else if (ip.startsWith("10.")) {
            score += 50;
        } else if (isRfc1918ClassB(ip)) {
            score += 35;
        } else {
            score += 5;
        }

        if (requestHost != null && ip.equals(requestHost.trim())) {
            score += 10;
        }
        return score;
    }

    private static boolean isRfc1918ClassB(String ip) {
        if (!ip.startsWith("172.")) {
            return false;
        }
        int secondDot = ip.indexOf('.', 4);
        if (secondDot < 0) {
            return false;
        }
        try {
            int octet = Integer.parseInt(ip.substring(4, secondDot));
            return octet >= 16 && octet <= 31;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private static String buildUrl(String scheme, String host, int port, String path) {
        boolean defaultPort = ("http".equals(scheme) && port == 80)
                || ("https".equals(scheme) && port == 443);
        if (defaultPort) {
            return scheme + "://" + host + path;
        }
        return scheme + "://" + host + ":" + port + path;
    }

    private static String normalizeAndValidateContentType(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "contentType is required. Allowed MIME types: image/jpeg, image/png, image/webp"
            );
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        int semi = normalized.indexOf(';');
        if (semi >= 0) {
            normalized = normalized.substring(0, semi).trim();
        }
        if (!ALLOWED_IMAGE_MIMES.contains(normalized)) {
            throw new IllegalArgumentException(
                    "Unsupported contentType '" + raw + "'. Allowed MIME types: image/jpeg, image/png, image/webp"
            );
        }
        return normalized;
    }

    private static String extensionForContentType(String contentType) {
        if ("image/png".equals(contentType)) {
            return ".png";
        }
        if ("image/webp".equals(contentType)) {
            return ".webp";
        }
        return ".jpg";
    }

    private static String stripWhitespace(String input) {
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (!Character.isWhitespace(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String sanitizeFileName(String raw, String fallback) {
        if (raw == null || raw.trim().isEmpty()) {
            return fallback;
        }
        String cleaned = raw.trim().replace('\\', '_').replace('/', '_');
        if (cleaned.length() > 255) {
            cleaned = cleaned.substring(0, 255);
        }
        return cleaned;
    }

    private static String sanitizeCaption(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        return trimmed.length() <= 512 ? trimmed : trimmed.substring(0, 512);
    }

    private static Integer normalizePositiveDimension(Integer value) {
        return (value != null && value.intValue() > 0) ? value : null;
    }

    private static int normalizeTrajectoryLimit(int limit) {
        if (limit <= 0) {
            return MAX_TRAJECTORY_POINTS_PER_PARTICIPANT;
        }
        return Math.min(limit, MAX_TRAJECTORY_POINTS_PER_PARTICIPANT);
    }

    private static List<TrajectoryPoint> copyTailPoints(List<TrajectoryPoint> source, int limit) {
        if (source == null || source.isEmpty()) {
            return Collections.emptyList();
        }
        int start = Math.max(0, source.size() - limit);
        List<TrajectoryPoint> out = new ArrayList<>(source.size() - start);
        for (int i = start; i < source.size(); i++) {
            out.add(copyTrajectoryPoint(source.get(i)));
        }
        return out;
    }

    private static TrajectoryPoint copyTrajectoryPoint(TrajectoryPoint pt) {
        return new TrajectoryPoint(
                pt.getParticipantId(),
                pt.getX(),
                pt.getY(),
                pt.getLat(),
                pt.getLng(),
                pt.getAccuracy(),
                pt.getSpeed(),
                pt.getSource(),
                pt.getTimestamp()
        );
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static void validateFinite(double value, String fieldName) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(fieldName + " must be finite");
        }
    }

    private static void validateOptionalFinite(Double value, String fieldName) {
        if (value != null && !Double.isFinite(value.doubleValue())) {
            throw new IllegalArgumentException(fieldName + " must be finite");
        }
    }

    private static final class LanCandidate {
        private final String interfaceName;
        private final String displayName;
        private final String ip;
        private final int score;

        private LanCandidate(String interfaceName, String displayName, String ip, int score) {
            this.interfaceName = interfaceName;
            this.displayName = displayName;
            this.ip = ip;
            this.score = score;
        }
    }
}
