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
package cn.crowdos.server.ops;

import cn.crowdos.server.config.CrowdOSOpsProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Per-client-IP token-bucket HTTP rate-limiting filter protecting CrowdOS {@code /api/**}
 * routes across three traffic classes: {@code AUTH} ({@code /api/v1/auth/**}),
 * {@code UPLOAD} ({@code /api/v1/media/upload}), and {@code API} (all other {@code /api/**}).
 *
 * <p>Operational endpoints ({@code /actuator/**}, {@code /api/v1/system/health},
 * {@code /api/v1/events/stream}) and all non-{@code /api/} SPA/static routes bypass throttling
 * completely. Stale client buckets are periodically evicted to keep memory usage bounded.</p>
 */
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class ApiRateLimitFilter extends OncePerRequestFilter implements Ordered {

    public static final String HEADER_RATE_LIMIT = "X-RateLimit-Limit";
    public static final String HEADER_RATE_LIMIT_REMAINING = "X-RateLimit-Remaining";
    public static final String HEADER_RETRY_AFTER = "Retry-After";

    private static final String API_PREFIX = "/api/";
    private static final String ACTUATOR_PREFIX = "/actuator";
    private static final String HEALTH_PATH = "/api/v1/system/health";
    private static final String SSE_PATH = "/api/v1/events/stream";
    private static final String AUTH_PREFIX = "/api/v1/auth";
    private static final String UPLOAD_PATH = "/api/v1/media/upload";

    private static final int MAX_TRACKED_BUCKETS = 10_000;
    private static final long STALE_TTL_NANOS = TimeUnit.MINUTES.toNanos(10L);
    private static final long CLEANUP_INTERVAL_REQUESTS = 256L;
    private static final double NANOS_PER_MINUTE = 60_000_000_000.0;
    private static final int MAX_CLIENT_IP_LENGTH = 64;

    private final CrowdOSOpsProperties opsProperties;
    private final CrowdOSMetricsBinder metricsBinder;
    private final ObjectMapper objectMapper;
    private final LongSupplier nanoClock;

    private final ConcurrentHashMap<String, TokenBucket> buckets = new ConcurrentHashMap<>();
    private final AtomicLong requestCounter = new AtomicLong(0L);
    private final AtomicBoolean cleanupInProgress = new AtomicBoolean(false);

    public ApiRateLimitFilter(
            CrowdOSOpsProperties opsProperties,
            CrowdOSMetricsBinder metricsBinder,
            ObjectMapper objectMapper) {
        this(opsProperties, metricsBinder, objectMapper, System::nanoTime);
    }

    ApiRateLimitFilter(
            CrowdOSOpsProperties opsProperties,
            CrowdOSMetricsBinder metricsBinder,
            ObjectMapper objectMapper,
            LongSupplier nanoClock) {
        this.opsProperties = opsProperties != null ? opsProperties : new CrowdOSOpsProperties();
        this.metricsBinder = metricsBinder;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.nanoClock = nanoClock != null ? nanoClock : System::nanoTime;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 20;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (!opsProperties.isRateLimitEnabled()) {
            filterChain.doFilter(request, response);
            return;
        }

        String method = request.getMethod() == null ? "GET" : request.getMethod().toUpperCase(Locale.ROOT);
        if ("OPTIONS".equals(method)) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = resolveNormalizedPath(request);
        if (isBypassedPath(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        BucketType bucketType = classifyBucket(path);
        int limitPerMinute = resolveLimitForBucket(bucketType);
        String clientIp = resolveClientIp(request);
        String bucketKey = clientIp + "|" + bucketType.name();

        long nowNanos = nanoClock.getAsLong();
        maybeEvictStaleBuckets(nowNanos);

        TokenBucket bucket = buckets.computeIfAbsent(
                bucketKey,
                key -> new TokenBucket(limitPerMinute, nowNanos)
        );
        ConsumeResult result = bucket.tryConsume(nowNanos, limitPerMinute);

        response.setHeader(HEADER_RATE_LIMIT, String.valueOf(limitPerMinute));
        response.setHeader(HEADER_RATE_LIMIT_REMAINING, String.valueOf(result.remaining));

        if (!result.allowed) {
            if (metricsBinder != null) {
                metricsBinder.recordRateLimited();
            }
            writeTooManyRequests(response, bucketType, result.retryAfterSeconds);
            return;
        }

        filterChain.doFilter(request, response);
    }

    /**
     * Returns the current number of tracked client rate-limit buckets.
     *
     * @return active bucket map size
     */
    public int getTrackedBucketCount() {
        return buckets.size();
    }

    private static boolean isBypassedPath(String path) {
        if (path == null || path.isEmpty()) {
            return true;
        }
        if (ACTUATOR_PREFIX.equals(path) || path.startsWith(ACTUATOR_PREFIX + "/")) {
            return true;
        }
        if (HEALTH_PATH.equals(path) || SSE_PATH.equals(path)) {
            return true;
        }
        return !path.startsWith(API_PREFIX);
    }

    private static BucketType classifyBucket(String path) {
        if (AUTH_PREFIX.equals(path) || path.startsWith(AUTH_PREFIX + "/")) {
            return BucketType.AUTH;
        }
        if (UPLOAD_PATH.equals(path) || path.startsWith(UPLOAD_PATH + "/")) {
            return BucketType.UPLOAD;
        }
        return BucketType.API;
    }

    private int resolveLimitForBucket(BucketType bucketType) {
        if (bucketType == BucketType.AUTH) {
            return Math.max(1, opsProperties.getAuthRequestsPerMinute());
        }
        if (bucketType == BucketType.UPLOAD) {
            return Math.max(1, opsProperties.getUploadRequestsPerMinute());
        }
        return Math.max(1, opsProperties.getApiRequestsPerMinute());
    }

    private static String resolveClientIp(HttpServletRequest request) {
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.trim().isEmpty()) {
            int commaIdx = forwardedFor.indexOf(',');
            String firstIp = (commaIdx >= 0 ? forwardedFor.substring(0, commaIdx) : forwardedFor).trim();
            if (!firstIp.isEmpty()) {
                return truncateClientIp(firstIp);
            }
        }
        String remoteAddr = request.getRemoteAddr();
        if (remoteAddr != null && !remoteAddr.trim().isEmpty()) {
            return truncateClientIp(remoteAddr.trim());
        }
        return "unknown";
    }

    private static String truncateClientIp(String ip) {
        return ip.length() <= MAX_CLIENT_IP_LENGTH ? ip : ip.substring(0, MAX_CLIENT_IP_LENGTH);
    }

    private static String resolveNormalizedPath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) {
            return "";
        }
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            uri = uri.substring(contextPath.length());
        }
        return uri;
    }

    private void maybeEvictStaleBuckets(long nowNanos) {
        long count = requestCounter.incrementAndGet();
        boolean overCapacity = buckets.size() >= MAX_TRACKED_BUCKETS;
        if (!overCapacity && (count % CLEANUP_INTERVAL_REQUESTS != 0L)) {
            return;
        }
        if (!cleanupInProgress.compareAndSet(false, true)) {
            return;
        }
        try {
            Iterator<Map.Entry<String, TokenBucket>> iterator = buckets.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<String, TokenBucket> entry = iterator.next();
                if (nowNanos - entry.getValue().getLastAccessNanos() > STALE_TTL_NANOS) {
                    iterator.remove();
                }
            }
            if (buckets.size() >= MAX_TRACKED_BUCKETS) {
                int targetSize = (MAX_TRACKED_BUCKETS * 3) / 4;
                Iterator<Map.Entry<String, TokenBucket>> overflowIt = buckets.entrySet().iterator();
                while (overflowIt.hasNext() && buckets.size() > targetSize) {
                    overflowIt.next();
                    overflowIt.remove();
                }
            }
        } finally {
            cleanupInProgress.set(false);
        }
    }

    private void writeTooManyRequests(
            HttpServletResponse response,
            BucketType bucketType,
            long retryAfterSeconds) throws IOException {
        response.setStatus(429);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json;charset=UTF-8");
        response.setHeader(HEADER_RETRY_AFTER, String.valueOf(retryAfterSeconds));
        response.setHeader("Access-Control-Allow-Origin", "*");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "Rate limit exceeded");
        body.put("bucket", bucketType.name());
        body.put("retryAfterSeconds", Long.valueOf(retryAfterSeconds));

        byte[] payload = objectMapper.writeValueAsBytes(body);
        response.setContentLength(payload.length);
        response.getOutputStream().write(payload);
        response.getOutputStream().flush();
    }

    public enum BucketType {
        AUTH,
        UPLOAD,
        API
    }

    private static final class ConsumeResult {
        private final boolean allowed;
        private final int remaining;
        private final long retryAfterSeconds;

        private ConsumeResult(boolean allowed, int remaining, long retryAfterSeconds) {
            this.allowed = allowed;
            this.remaining = remaining;
            this.retryAfterSeconds = retryAfterSeconds;
        }
    }

    private static final class TokenBucket {
        private double tokens;
        private long lastRefillNanos;
        private volatile long lastAccessNanos;

        private TokenBucket(int initialCapacity, long nowNanos) {
            this.tokens = Math.max(1, initialCapacity);
            this.lastRefillNanos = nowNanos;
            this.lastAccessNanos = nowNanos;
        }

        private synchronized ConsumeResult tryConsume(long nowNanos, int capacity) {
            double effectiveCapacity = Math.max(1, capacity);
            long elapsedNanos = Math.max(0L, nowNanos - lastRefillNanos);
            if (elapsedNanos > 0L) {
                double addedTokens = (elapsedNanos * effectiveCapacity) / NANOS_PER_MINUTE;
                tokens = Math.min(effectiveCapacity, tokens + addedTokens);
                lastRefillNanos = nowNanos;
            }
            if (tokens > effectiveCapacity) {
                tokens = effectiveCapacity;
            }
            lastAccessNanos = nowNanos;

            if (tokens >= 1.0) {
                tokens -= 1.0;
                int remaining = Math.max(0, (int) Math.floor(tokens));
                return new ConsumeResult(true, remaining, 0L);
            }

            double deficit = 1.0 - tokens;
            double tokensPerSecond = effectiveCapacity / 60.0;
            long retryAfter = Math.max(1L, (long) Math.ceil(deficit / tokensPerSecond));
            return new ConsumeResult(false, 0, retryAfter);
        }

        private long getLastAccessNanos() {
            return lastAccessNanos;
        }
    }
}
