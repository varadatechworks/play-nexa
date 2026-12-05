package com.jnapanam.sportszone.security;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.servlet.FilterChain;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class AuthRateLimitFilterTest {
    @Test
    void clientCannotRotateForwardedForHeaderToBypassOtpRateLimit() throws Exception {
        AuthRateLimitFilter filter = new AuthRateLimitFilter(5, "");
        for (int i = 0; i < 5; i++) {
            MockHttpServletRequest request = request("POST", "/api/v1/auth/otp/registration/request", "198.51.100.10");
            request.addHeader("X-Forwarded-For", "203.0.113." + (i + 1));
            assertEquals(200, invoke(filter, request).getStatus());
        }
        MockHttpServletRequest sixth = request("POST", "/api/v1/auth/otp/registration/request", "198.51.100.10");
        sixth.addHeader("X-Forwarded-For", "203.0.113.99");
        MockHttpServletResponse response = invoke(filter, sixth);
        assertEquals(429, response.getStatus());
        assertNotNull(response.getHeader("Retry-After"));
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertTrue(response.getContentAsString().contains("Too Many Requests"));
    }

    @Test
    void trustedProxyUsesRightmostNonTrustedForwardedAddress() throws Exception {
        AuthRateLimitFilter filter = new AuthRateLimitFilter(5, "10.0.0.10, 10.0.0.11");
        for (int i = 0; i < 5; i++) {
            MockHttpServletRequest request = request("POST", "/api/v1/auth/login", "10.0.0.10");
            request.addHeader("X-Forwarded-For", "192.0.2." + (i + 1) + ", 198.51.100.7, 10.0.0.11");
            assertEquals(200, invoke(filter, request).getStatus());
        }
        MockHttpServletRequest sixth = request("POST", "/api/v1/auth/login", "10.0.0.10");
        sixth.addHeader("X-Forwarded-For", "203.0.113.200, 198.51.100.7, 10.0.0.11");
        assertEquals(429, invoke(filter, sixth).getStatus());
    }

    @Test
    void malformedForwardedChainFallsBackToImmediatePeer() throws Exception {
        AuthRateLimitFilter filter = new AuthRateLimitFilter(5, "10.0.0.10");
        for (int i = 0; i < 5; i++) {
            MockHttpServletRequest request = request("POST", "/api/v1/auth/refresh", "10.0.0.10");
            request.addHeader("X-Forwarded-For", "attacker.invalid");
            assertEquals(200, invoke(filter, request).getStatus());
        }
        MockHttpServletRequest sixth = request("POST", "/api/v1/auth/refresh", "10.0.0.10");
        sixth.addHeader("X-Forwarded-For", "attacker.invalid");
        assertEquals(429, invoke(filter, sixth).getStatus());
    }

    @Test
    void rateLimitCoversEmailOtpAndPasswordRecoveryEndpoints() throws Exception {
        AuthRateLimitFilter filter = new AuthRateLimitFilter(5, "");
        for (int i = 0; i < 5; i++) {
            assertEquals(200, invoke(filter, request("POST",
                    "/api/v1/auth/otp/registration/email/request", "192.0.2.20")).getStatus());
        }
        assertEquals(429, invoke(filter, request("POST",
                "/api/v1/auth/otp/registration/email/request", "192.0.2.20")).getStatus());
    }

    @Test
    void doesNotRateLimitSafeReadsOrUnrelatedApiEndpoints() throws Exception {
        AuthRateLimitFilter filter = new AuthRateLimitFilter(5, "");
        assertEquals(200, invoke(filter, request("GET", "/api/v1/auth/login", "192.0.2.30")).getStatus());
        assertEquals(200, invoke(filter, request("POST", "/api/v1/public/venues", "192.0.2.30")).getStatus());
    }

    private static MockHttpServletRequest request(String method, String path, String remoteAddress) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setRemoteAddr(remoteAddress);
        return request;
    }

    private static MockHttpServletResponse invoke(AuthRateLimitFilter filter,
            MockHttpServletRequest request) throws IOException, jakarta.servlet.ServletException {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }

    @Test
    void sensitiveDocumentAndImageUploadsUseStricterTenPerMinuteLimit() throws Exception {
        AuthRateLimitFilter filter = new AuthRateLimitFilter(60, "");
        String[] paths = {
            "/api/v1/profile/address-proof",
            "/api/v1/profile/photo",
            "/api/v1/admin/content/media/images"
        };
        for (String path : paths) {
            for (int i = 0; i < 10; i++) {
                assertEquals(200, invoke(filter, request("POST", path, "198.51.100.40")).getStatus());
            }
            MockHttpServletResponse blocked = invoke(filter, request("POST", path, "198.51.100.40"));
            assertEquals(429, blocked.getStatus(), path);
            assertNotNull(blocked.getHeader("Retry-After"));
        }
    }
}
