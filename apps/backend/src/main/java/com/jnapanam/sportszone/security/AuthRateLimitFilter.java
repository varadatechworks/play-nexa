package com.jnapanam.sportszone.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Per-process fixed-window protection for authentication and credential recovery endpoints.
 *
 * Forwarded client addresses are accepted only when the immediate peer is an explicitly
 * trusted proxy. The proxy must overwrite/append X-Forwarded-For correctly; the rightmost
 * non-trusted address is selected so a client-supplied leftmost value cannot spoof identity.
 */
@Component
@Order(-110)
public class AuthRateLimitFilter extends OncePerRequestFilter {
    private static final int CLEANUP_THRESHOLD = 10_000;
    private static final int MAX_TRACKED_CLIENTS = 20_000;
    private static final String OVERFLOW_KEY = "__rate_limit_overflow__";
    private static final AtomicLong REQUEST_SEQUENCE = new AtomicLong();

    private final ConcurrentHashMap<String, Window> requests = new ConcurrentHashMap<>();
    private final int limit;
    private final int uploadLimit;
    private final Set<String> trustedProxies;

    public AuthRateLimitFilter(
            @Value("${app.security.auth-rate-limit-per-minute:60}") int limit,
            @Value("${app.security.trusted-proxy-addresses:}") String trustedProxyAddresses) {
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
        long minute = now / 60;
        if (requests.size() > CLEANUP_THRESHOLD) {
            requests.entrySet().removeIf(entry -> entry.getValue().minute() < minute - 2);
        }

        String client = clientAddress(request);
        String path = request.getRequestURI();
        String key = client + ":" + path;
        if (requests.size() >= MAX_TRACKED_CLIENTS && !requests.containsKey(key)) {
            key = OVERFLOW_KEY + ":" + path;
        }

        Window window = requests.compute(key, (ignored, current) ->
                current == null || current.minute() != minute
                        ? new Window(minute, 1)
                        : new Window(minute, current.count() + 1));
        int endpointLimit = isUploadPath(path) ? uploadLimit : limit;
        if (window.count() > endpointLimit) {
            response.setStatus(429);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.setHeader("Cache-Control", "no-store");
            response.setHeader("Retry-After", Long.toString(60 - (now % 60)));
            response.getWriter().write(
                    "{\"title\":\"Too Many Requests\",\"status\":429,\"detail\":\"Please retry after one minute\"}");
            return;
        }
        chain.doFilter(request, response);

        // Periodic cleanup also runs on rejected requests (before the decision above).
        if ((REQUEST_SEQUENCE.incrementAndGet() & 1023) == 0 && requests.size() > CLEANUP_THRESHOLD) {
            requests.entrySet().removeIf(entry -> entry.getValue().minute() < minute - 2);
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
            // Never trust a client-controlled X-Forwarded-For header by default.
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

    private static String normalizeIp(String value) {
        if (value == null || value.isBlank() || !value.matches("[0-9a-fA-F:.]+")) return null;
        try {
            return InetAddress.getByName(value).getHostAddress();
        } catch (Exception ignored) {
            return null;
        }
    }

    private record Window(long minute, int count) {}
}
