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

import cn.crowdos.server.config.CrowdOSMediaProperties;
import cn.crowdos.server.model.V16Models;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Pure-JDK, zero-dependency S3 / MinIO {@link MediaStorageProvider} implementing AWS Signature V4
 * ({@code AWS4-HMAC-SHA256}) over {@link HttpURLConnection} for {@code PUT}, {@code GET}, and
 * {@code DELETE} object operations.
 *
 * <p>Supports path-style URLs ({@code endpoint/bucket/key}, default for MinIO and self-hosted
 * S3-compatible gateways) as well as virtual-hosted-style URLs ({@code bucket.host/key}).</p>
 */
public class S3MediaStorageProvider implements MediaStorageProvider {

    public static final String STORAGE_TYPE = "S3";

    private static final Logger LOGGER = LoggerFactory.getLogger(S3MediaStorageProvider.class);
    private static final String SERVICE_NAME = "s3";
    private static final String AWS4_ALGORITHM = "AWS4-HMAC-SHA256";
    private static final String HMAC_SHA256 = "HmacSHA256";
    private static final byte[] EMPTY_BYTES = new byte[0];
    private static final String EMPTY_SHA256 =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
    private static final DateTimeFormatter AMZ_DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.US).withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DATE_STAMP_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd", Locale.US).withZone(ZoneOffset.UTC);
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 30_000;

    private final String endpoint;
    private final String region;
    private final String bucket;
    private final String keyPrefix;
    private final String accessKey;
    private final String secretKey;
    private final boolean pathStyleAccess;
    private final Clock clock;

    public S3MediaStorageProvider(CrowdOSMediaProperties properties) {
        this(
                properties == null ? null : properties.getS3Endpoint(),
                properties == null ? "us-east-1" : properties.getS3Region(),
                properties == null ? null : properties.getS3Bucket(),
                properties == null ? "crowdos-media" : properties.getS3KeyPrefix(),
                properties == null ? null : properties.getS3AccessKey(),
                properties == null ? null : properties.getS3SecretKey(),
                properties == null || properties.isS3PathStyleAccess(),
                Clock.systemUTC()
        );
    }

    public S3MediaStorageProvider(
            String endpoint,
            String region,
            String bucket,
            String keyPrefix,
            String accessKey,
            String secretKey,
            boolean pathStyleAccess) {
        this(endpoint, region, bucket, keyPrefix, accessKey, secretKey, pathStyleAccess, Clock.systemUTC());
    }

    S3MediaStorageProvider(
            String endpoint,
            String region,
            String bucket,
            String keyPrefix,
            String accessKey,
            String secretKey,
            boolean pathStyleAccess,
            Clock clock) {
        if (endpoint == null || endpoint.trim().isEmpty()) {
            throw new IllegalArgumentException("crowdos.media.s3-endpoint must not be blank when storage-type=S3");
        }
        if (bucket == null || bucket.trim().isEmpty()) {
            throw new IllegalArgumentException("crowdos.media.s3-bucket must not be blank when storage-type=S3");
        }
        if (accessKey == null || accessKey.trim().isEmpty()) {
            throw new IllegalArgumentException("crowdos.media.s3-access-key must not be blank when storage-type=S3");
        }
        if (secretKey == null || secretKey.trim().isEmpty()) {
            throw new IllegalArgumentException("crowdos.media.s3-secret-key must not be blank when storage-type=S3");
        }
        this.endpoint = stripTrailingSlash(endpoint.trim());
        this.region = (region == null || region.trim().isEmpty()) ? "us-east-1" : region.trim();
        this.bucket = bucket.trim();
        this.keyPrefix = normalizePrefix(keyPrefix);
        this.accessKey = accessKey.trim();
        this.secretKey = secretKey.trim();
        this.pathStyleAccess = pathStyleAccess;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    @Override
    public String getStorageType() {
        return STORAGE_TYPE;
    }

    @Override
    public String store(String mediaId, String contentType, byte[] bytes) {
        if (mediaId == null || mediaId.trim().isEmpty()) {
            throw new IllegalArgumentException("mediaId must not be null or blank");
        }
        if (bytes == null) {
            throw new IllegalArgumentException("Media payload bytes must not be null");
        }
        String safeStem = LocalDiskMediaStorageProvider.sanitizeMediaFileStem(mediaId.trim());
        String ext = LocalDiskMediaStorageProvider.extensionForMime(contentType);
        String objectKey = buildObjectKey(safeStem + ext);
        String effectiveContentType = (contentType == null || contentType.trim().isEmpty())
                ? "application/octet-stream"
                : contentType.trim();

        HttpResult result = executeSignedRequest("PUT", objectKey, effectiveContentType, bytes);
        if (result.statusCode < 200 || result.statusCode >= 300) {
            throw new IllegalStateException(
                    "S3 PUT failed for key '" + objectKey + "' (HTTP " + result.statusCode + "): "
                            + result.bodySnippet()
            );
        }
        return objectKey;
    }

    @Override
    public byte[] load(String storageRef) {
        String objectKey = normalizeObjectKey(storageRef);
        if (objectKey == null) {
            return null;
        }
        HttpResult result = executeSignedRequest("GET", objectKey, null, null);
        if (result.statusCode == HttpURLConnection.HTTP_NOT_FOUND) {
            return null;
        }
        if (result.statusCode >= 200 && result.statusCode < 300) {
            return result.body == null ? EMPTY_BYTES : result.body;
        }
        throw new IllegalStateException(
                "S3 GET failed for key '" + objectKey + "' (HTTP " + result.statusCode + "): "
                        + result.bodySnippet()
        );
    }

    @Override
    public void delete(String storageRef) {
        String objectKey = normalizeObjectKey(storageRef);
        if (objectKey == null) {
            return;
        }
        try {
            HttpResult result = executeSignedRequest("DELETE", objectKey, null, null);
            if (result.statusCode == HttpURLConnection.HTTP_NOT_FOUND
                    || (result.statusCode >= 200 && result.statusCode < 300)) {
                return;
            }
            LOGGER.warn("S3 DELETE for key '{}' returned HTTP {}: {}",
                    objectKey, result.statusCode, result.bodySnippet());
        } catch (RuntimeException ex) {
            LOGGER.warn("S3 DELETE for key '{}' failed: {}", objectKey, ex.getMessage());
        }
    }

    @Override
    public V16Models.MediaStorageStatusView getStatusView() {
        boolean configured = !endpoint.isEmpty()
                && !bucket.isEmpty()
                && !accessKey.isEmpty()
                && !secretKey.isEmpty();
        return new V16Models.MediaStorageStatusView(
                STORAGE_TYPE,
                endpoint,
                bucket,
                region,
                keyPrefix,
                configured
        );
    }

    private String buildObjectKey(String fileName) {
        if (keyPrefix.isEmpty()) {
            return fileName;
        }
        return keyPrefix + "/" + fileName;
    }

    private HttpResult executeSignedRequest(
            String method,
            String objectKey,
            String contentType,
            byte[] payload) {
        TargetUrl target = resolveTargetUrl(objectKey);
        byte[] effectivePayload = payload == null ? EMPTY_BYTES : payload;
        String payloadHash = effectivePayload.length == 0 ? EMPTY_SHA256 : sha256Hex(effectivePayload);

        ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(ZoneOffset.UTC);
        String amzDate = AMZ_DATE_FORMAT.format(now);
        String dateStamp = DATE_STAMP_FORMAT.format(now);

        String authorization = buildSigV4Authorization(
                method,
                target.canonicalUri,
                target.hostHeader,
                amzDate,
                dateStamp,
                payloadHash
        );

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(target.fullUrl).openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setUseCaches(false);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("Host", target.hostHeader);
            conn.setRequestProperty("x-amz-date", amzDate);
            conn.setRequestProperty("x-amz-content-sha256", payloadHash);
            conn.setRequestProperty("Authorization", authorization);
            if (contentType != null && !contentType.isEmpty()) {
                conn.setRequestProperty("Content-Type", contentType);
            }
            if ("PUT".equals(method)) {
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(effectivePayload.length);
                try (OutputStream out = conn.getOutputStream()) {
                    out.write(effectivePayload);
                    out.flush();
                }
            }

            int status = conn.getResponseCode();
            InputStream stream = (status >= 200 && status < 400) ? conn.getInputStream() : conn.getErrorStream();
            byte[] respBytes = readAllBytes(stream);
            return new HttpResult(status, respBytes);
        } catch (IOException ex) {
            throw new IllegalStateException(
                    "S3 " + method + " request to " + target.fullUrl + " failed: " + ex.getMessage(), ex
            );
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    String buildSigV4Authorization(
            String method,
            String canonicalUri,
            String hostHeader,
            String amzDate,
            String dateStamp,
            String payloadHash) {
        String canonicalHeaders = "host:" + hostHeader + "\n"
                + "x-amz-content-sha256:" + payloadHash + "\n"
                + "x-amz-date:" + amzDate + "\n";
        String signedHeaders = "host;x-amz-content-sha256;x-amz-date";

        String canonicalRequest = method + "\n"
                + canonicalUri + "\n"
                + "\n"
                + canonicalHeaders + "\n"
                + signedHeaders + "\n"
                + payloadHash;

        String credentialScope = dateStamp + "/" + region + "/" + SERVICE_NAME + "/aws4_request";
        String stringToSign = AWS4_ALGORITHM + "\n"
                + amzDate + "\n"
                + credentialScope + "\n"
                + sha256Hex(canonicalRequest.getBytes(StandardCharsets.UTF_8));

        byte[] signingKey = deriveSigningKey(secretKey, dateStamp, region, SERVICE_NAME);
        String signature = hexLower(hmacSha256(signingKey, stringToSign.getBytes(StandardCharsets.UTF_8)));

        return AWS4_ALGORITHM
                + " Credential=" + accessKey + "/" + credentialScope
                + ", SignedHeaders=" + signedHeaders
                + ", Signature=" + signature;
    }

    private TargetUrl resolveTargetUrl(String objectKey) {
        URI base = URI.create(endpoint);
        String scheme = base.getScheme() == null ? "http" : base.getScheme().toLowerCase(Locale.ROOT);
        String baseHost = base.getHost();
        if (baseHost == null || baseHost.trim().isEmpty()) {
            throw new IllegalArgumentException("Invalid S3 endpoint URI (missing host): " + endpoint);
        }
        int port = base.getPort();
        boolean nonDefaultPort = port > 0
                && !(("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443));

        String basePath = base.getRawPath() == null ? "" : stripTrailingSlash(base.getRawPath());
        String encodedKey = uriEncodePath(objectKey);

        String hostHeader;
        String canonicalUri;
        if (pathStyleAccess) {
            hostHeader = nonDefaultPort ? (baseHost + ":" + port) : baseHost;
            canonicalUri = basePath + "/" + uriEncodeSegment(bucket) + "/" + encodedKey;
        } else {
            String virtualHost = bucket + "." + baseHost;
            hostHeader = nonDefaultPort ? (virtualHost + ":" + port) : virtualHost;
            canonicalUri = basePath + "/" + encodedKey;
        }
        if (!canonicalUri.startsWith("/")) {
            canonicalUri = "/" + canonicalUri;
        }
        String fullUrl = scheme + "://" + hostHeader + canonicalUri;
        return new TargetUrl(fullUrl, hostHeader, canonicalUri);
    }

    private static byte[] deriveSigningKey(String secretKey, String dateStamp, String region, String service) {
        byte[] kSecret = ("AWS4" + secretKey).getBytes(StandardCharsets.UTF_8);
        byte[] kDate = hmacSha256(kSecret, dateStamp.getBytes(StandardCharsets.UTF_8));
        byte[] kRegion = hmacSha256(kDate, region.getBytes(StandardCharsets.UTF_8));
        byte[] kService = hmacSha256(kRegion, service.getBytes(StandardCharsets.UTF_8));
        return hmacSha256(kService, "aws4_request".getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] hmacSha256(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(key, HMAC_SHA256));
            return mac.doFinal(data);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA256 unavailable in JDK runtime", ex);
        }
    }

    static String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return hexLower(md.digest(data == null ? EMPTY_BYTES : data));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("SHA-256 unavailable in JDK runtime", ex);
        }
    }

    private static String hexLower(byte[] bytes) {
        char[] hex = new char[bytes.length * 2];
        final char[] digits = "0123456789abcdef".toCharArray();
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            hex[i * 2] = digits[v >>> 4];
            hex[i * 2 + 1] = digits[v & 0x0F];
        }
        return new String(hex);
    }

    private static String uriEncodePath(String key) {
        String[] parts = key.split("/");
        StringBuilder sb = new StringBuilder(key.length() + 16);
        boolean first = true;
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (!first) {
                sb.append('/');
            }
            sb.append(uriEncodeSegment(part));
            first = false;
        }
        return sb.toString();
    }

    private static String uriEncodeSegment(String segment) {
        byte[] utf8 = segment.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder(utf8.length);
        final char[] upperHex = "0123456789ABCDEF".toCharArray();
        for (byte b : utf8) {
            int ch = b & 0xFF;
            if ((ch >= 'A' && ch <= 'Z')
                    || (ch >= 'a' && ch <= 'z')
                    || (ch >= '0' && ch <= '9')
                    || ch == '-' || ch == '_' || ch == '.' || ch == '~') {
                sb.append((char) ch);
            } else {
                sb.append('%');
                sb.append(upperHex[ch >>> 4]);
                sb.append(upperHex[ch & 0x0F]);
            }
        }
        return sb.toString();
    }

    private static String normalizePrefix(String rawPrefix) {
        if (rawPrefix == null) {
            return "";
        }
        String trimmed = rawPrefix.trim().replace('\\', '/');
        while (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1);
        }
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static String normalizeObjectKey(String storageRef) {
        if (storageRef == null || storageRef.trim().isEmpty()) {
            return null;
        }
        String normalized = storageRef.trim().replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        return normalized.isEmpty() ? null : normalized;
    }

    private static String stripTrailingSlash(String value) {
        String out = value;
        while (out.endsWith("/")) {
            out = out.substring(0, out.length() - 1);
        }
        return out;
    }

    private static byte[] readAllBytes(InputStream in) throws IOException {
        if (in == null) {
            return EMPTY_BYTES;
        }
        try (InputStream stream = in; ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = stream.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        }
    }

    private static final class TargetUrl {
        final String fullUrl;
        final String hostHeader;
        final String canonicalUri;

        TargetUrl(String fullUrl, String hostHeader, String canonicalUri) {
            this.fullUrl = fullUrl;
            this.hostHeader = hostHeader;
            this.canonicalUri = canonicalUri;
        }
    }

    private static final class HttpResult {
        final int statusCode;
        final byte[] body;

        HttpResult(int statusCode, byte[] body) {
            this.statusCode = statusCode;
            this.body = body;
        }

        String bodySnippet() {
            if (body == null || body.length == 0) {
                return "";
            }
            String text = new String(body, StandardCharsets.UTF_8).trim();
            return text.length() <= 300 ? text : text.substring(0, 300);
        }
    }
}
