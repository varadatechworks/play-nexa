package com.jnapanam.sportszone.security;

import com.jnapanam.sportszone.identity.dto.TokenResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** HttpOnly refresh-token cookie and strict Origin validation for browser-only auth endpoints. */
@Component
public class WebSessionCookieService {
    public static final String COOKIE_NAME = "PLAYNEXA_WEB_REFRESH";
    private static final String COOKIE_PATH = "/api/v1/auth/web";
    private final Set<String> allowedOrigins;
    private final boolean secure;

    public WebSessionCookieService(CorsProperties cors, Environment environment) {
        String appEnv = environment.getProperty("APP_ENV", "");
        this.secure = "prod".equalsIgnoreCase(appEnv) || "production".equalsIgnoreCase(appEnv)
                || environment.acceptsProfiles(Profiles.of("prod", "production"));
        this.allowedOrigins = cors.allowedOrigins() == null ? Set.of() : cors.allowedOrigins().stream()
                .map(WebSessionCookieService::normalizeOrigin)
                .filter(value -> value != null)
                .filter(value -> !secure || value.startsWith("https://"))
                .collect(Collectors.toUnmodifiableSet());
    }

    public void requireTrustedOrigin(HttpServletRequest request) {
        String origin = normalizeOrigin(request.getHeader("Origin"));
        if (origin == null || !allowedOrigins.contains(origin)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Untrusted web session origin");
        }
    }

    public void writeRefreshCookie(HttpServletResponse response, TokenResponse tokens) {
        if (tokens.refreshToken() == null || tokens.refreshToken().isBlank()) {
            throw new IllegalStateException("Authentication service did not issue a refresh token");
        }
        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, tokens.refreshToken())
                .httpOnly(true)
                .secure(secure)
                .sameSite(secure ? "None" : "Lax")
                .path(COOKIE_PATH)
                .maxAge(Duration.ofDays(14))
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader("Pragma", "no-cache");
    }

    public void clearRefreshCookie(HttpServletResponse response) {
        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, "")
                .httpOnly(true)
                .secure(secure)
                .sameSite(secure ? "None" : "Lax")
                .path(COOKIE_PATH)
                .maxAge(Duration.ZERO)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader("Pragma", "no-cache");
    }

    public TokenResponse withoutRefreshToken(TokenResponse tokens) {
        return new TokenResponse(tokens.tokenType(), tokens.accessToken(), tokens.accessTokenExpiresAt(), null);
    }

    private static String normalizeOrigin(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            URI uri = URI.create(raw);
            if (uri.getScheme() == null || uri.getHost() == null || uri.getUserInfo() != null
                    || (uri.getRawPath() != null && !uri.getRawPath().isEmpty())
                    || uri.getQuery() != null || uri.getFragment() != null) return null;
            return uri.getScheme().toLowerCase(Locale.ROOT) + "://" + uri.getRawAuthority().toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
