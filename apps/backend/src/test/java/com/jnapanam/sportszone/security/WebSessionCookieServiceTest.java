package com.jnapanam.sportszone.security;

import static org.junit.jupiter.api.Assertions.*;

import com.jnapanam.sportszone.identity.dto.TokenResponse;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MockEnvironment;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.server.ResponseStatusException;

class WebSessionCookieServiceTest {
    private static WebSessionCookieService service(boolean production) {
        MockEnvironment environment = new MockEnvironment();
        if (production) environment.setActiveProfiles("production");
        else environment.setActiveProfiles("local");
        return new WebSessionCookieService(new CorsProperties(List.of("https://portal.example.test")), environment);
    }

    @Test
    void productionCookieIsHttpOnlySecureSameSiteNoneAndScopedToWebAuth() {
        WebSessionCookieService service = service(true);
        MockHttpServletResponse response = new MockHttpServletResponse();
        TokenResponse tokens = new TokenResponse("Bearer", "access-token", Instant.now().plusSeconds(900), "refresh-secret");

        service.writeRefreshCookie(response, tokens);

        String cookie = response.getHeader(HttpHeaders.SET_COOKIE);
        assertNotNull(cookie);
        assertTrue(cookie.startsWith(WebSessionCookieService.COOKIE_NAME + "=refresh-secret"));
        assertTrue(cookie.contains("HttpOnly"));
        assertTrue(cookie.contains("Secure"));
        assertTrue(cookie.contains("SameSite=None"));
        assertTrue(cookie.contains("Path=/api/v1/auth/web"));
        assertTrue(cookie.contains("Max-Age=1209600"));
        assertEquals("no-store", response.getHeader(HttpHeaders.CACHE_CONTROL));
        assertNull(service.withoutRefreshToken(tokens).refreshToken());
    }

    @Test
    void localCookieUsesLaxAndDoesNotRequireSecureTransport() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        service(false).writeRefreshCookie(response,
                new TokenResponse("Bearer", "access-token", Instant.now().plusSeconds(900), "refresh-secret"));

        String cookie = response.getHeader(HttpHeaders.SET_COOKIE);
        assertTrue(cookie.contains("HttpOnly"));
        assertFalse(cookie.contains("Secure"));
        assertTrue(cookie.contains("SameSite=Lax"));
    }

    @Test
    void onlyConfiguredExactOriginsCanUseCookieSessionEndpoints() {
        WebSessionCookieService service = service(true);
        MockHttpServletRequest trusted = new MockHttpServletRequest();
        trusted.addHeader("Origin", "https://portal.example.test");
        assertDoesNotThrow(() -> service.requireTrustedOrigin(trusted));

        MockHttpServletRequest attacker = new MockHttpServletRequest();
        attacker.addHeader("Origin", "https://attacker.example.test");
        assertEquals(403, assertThrows(ResponseStatusException.class,
                () -> service.requireTrustedOrigin(attacker)).getStatusCode().value());

        assertEquals(403, assertThrows(ResponseStatusException.class,
                () -> service.requireTrustedOrigin(new MockHttpServletRequest())).getStatusCode().value());
    }

    @Test
    void logoutClearsOnlyTheScopedHttpOnlyCookie() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        service(true).clearRefreshCookie(response);

        String cookie = response.getHeader(HttpHeaders.SET_COOKIE);
        assertTrue(cookie.contains(WebSessionCookieService.COOKIE_NAME + "="));
        assertTrue(cookie.contains("HttpOnly"));
        assertTrue(cookie.contains("Secure"));
        assertTrue(cookie.contains("Max-Age=0"));
        assertTrue(cookie.contains("Path=/api/v1/auth/web"));
    }
}
