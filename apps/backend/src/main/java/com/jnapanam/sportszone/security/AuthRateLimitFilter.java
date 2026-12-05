package com.jnapanam.sportszone.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Database-backed, atomic fixed-window throttling for authentication, recovery and sensitive uploads.
 *
 * The counter is shared by every backend replica. Bucket keys are SHA-256 hashes of the client
 * address and endpoint, so raw IP addresses are not stored. If the counter store is unavailable,
 * protected endpoints fail closed with 503 rather than silently disabling abuse protection.
 *
 * Forwarded client addresses are accepted only when the immediate peer is an explicitly trusted
 * proxy. The proxy must overwrite/append X-Forwarded-For correctly; the rightmost non-trusted
 * address is selected so a client-supplied leftmost value cannot spoof identity.
 */
@Component
@Order(-110)
public class AuthRateLimitFilter extends OncePerRequestFilter {
    private static final AtomicLong REQUEST_SEQUENCE = new AtomicLong();
    private static final String UPSERT_COUNTER = """
            INSERT INTO api_rate_limit_buckets
                (bucket_key, window_started_at, request_count, expires_at)
            VALUES (?, date_trunc('minute', CURRENT_TIMESTAMP), 1,
                    CURRENT_TIMESTAMP + INTERVAL '3 minutes')
            ON CONFLICT (bucket_key) DO UPDATE
            SET window_started_at = CASE
                    WHEN api_rate_limit_buckets.window_started_at < date_trunc('minute', CURRENT_TIMESTAMP)
                    THEN date_trunc('minute', CURRENT_TIMESTAMP)
                    ELSE api_rate_limit_buckets.window_started_at
                END,
                request_count = CASE
                    WHEN api_rate_limit_buckets.window_started_at < date_trunc('minute', CURRENT_TIMESTAMP)
                    THEN 1
                    ELSE api_rate_limit_buckets.request_count + 1
                END,
                expires_at = CURRENT_TIMESTAMP + INTERVAL '3 minutes'
            RETURNING request_count
            """;

    private final int limit;
    private final int uploadLimit;
    private final Set<String> trustedProxies;
    private final JdbcTemplate jdbc;

    public AuthRateLimitFilter(
            JdbcTemplate jdbc,
            @Value("${app.security.auth-rate-limit-per-minute:60}") int limit,
            @Value("${app.security.trusted-proxy-addresses:}") String trustedProxyAddresses) {
        this.jdbc = jdbc;
        this.limit = Math.max(5, limit);
        this.uploadLimit = Math.max(3, Math.min(this.limit, 10));
        this.trustedProxies = Arrays.stream(trustedProxyAddresses == null ? new String[0] : trustedProxyAddresses.split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .map(AuthRateLimitFilter::normalizeIp)
                .filter(value -> value != null)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!("POST".equalsIgnoreCase(request.getMethod()) || "PUT".equalsIgnoreCase(request.getMethod()))) {
            return true;
        }
        String path = request.getRequestURI();
        return !(path.startsWith("/api/v1/auth/")
                || path.equals("/api/v1/profile/password")
                || isUploadPath(path));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        long now = Instant.now().getEpochSecond();
        String path = request.getRequestURI();
        String bucketKey = bucketKey(clientAddress(request) + ":" + path);
        int endpointLimit = isUploadPath(path) ? uploadLimit : limit;
        final Integer count;
        try {
            count = jdbc.queryForObject(UPSERT_COUNTER, Integer.class, bucketKey);
        } catch (RuntimeException unavailable) {
            // Authentication and identity-document endpoints must not run without abuse controls.
            response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.setHeader("Cache-Control", "no-store");
            response.setHeader("Retry-After", "30");
            response.getWriter().write(
                    "{\"title\":\"Service Unavailable\",\"status\":503,\"detail\":\"Security protection is temporarily unavailable. Please retry shortly.\"}");
            return;
        }
        if (count == null) {
            response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.setHeader("Cache-Control", "no-store");
            response.setHeader("Retry-After", "30");
            response.getWriter().write(
                    "{\"title\":\"Service Unavailable\",\"status\":503,\"detail\":\"Security protection is temporarily unavailable. Please retry shortly.\"}");
            return;
        }
        if (count > endpointLimit) {
            response.setStatus(HttpServletResponse.SC_TOO_MANY_REQUESTS);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.setHeader("Cache-Control", "no-store");
            response.setHeader("Retry-After", Long.toString(60 - (now % 60)));
            response.getWriter().write(
                    "{\"title\":\"Too Many Requests\",\"status\":429,\"detail\":\"Please retry after one minute\"}");
            return;
        }
        chain.doFilter(request, response);

        // Opportunistic TTL cleanup; counters remain shared and bounded by their expiry index.
        if ((REQUEST_SEQUENCE.incrementAndGet() & 1023) == 0) {
            try {
                jdbc.update("DELETE FROM api_rate_limit_buckets WHERE expires_at < CURRENT_TIMESTAMP");
            } catch (RuntimeException ignored) {
                // Cleanup is best-effort; expiry is still enforced on each bucket upsert.
            }
        }
    }

    private static boolean isUploadPath(String path) {
        return path.equals("/api/v1/profile/address-proof")
                || path.equals("/api/v1/profile/photo")
                || path.equals("/api/v1/admin/content/media/images");
    }

    private String clientAddress(HttpServletRequest request) {
        String remote = normalizeIp(request.getRemoteAddr());
        if (remote == null || !trustedProxies.contains(remote)) {
            return remote == null ? "unknown" : remote;
        }

        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || forwarded.isBlank()) return remote;
        String[] chain = forwarded.split(",");
        for (int i = chain.length - 1; i >= 0; i--) {
            String candidate = normalizeIp(chain[i].trim());
            if (candidate == null) return remote;
            if (!trustedProxies.contains(candidate)) return candidate;
        }
        return remote;
    }

    private static String bucketKey(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot derive security rate-limit key", ex);
        }
    }

    private static String normalizeIp(String value) {
        if (value == null || value.isBlank() || !value.matches("[0-9a-fA-F:.]+")) return null;
        try {
            return InetAddress.getByName(value).getHostAddress();
        } catch (Exception ignored) {
            return null;
        }
    }
}
