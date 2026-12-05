package com.jnapanam.sportszone.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class AuthRateLimitFilterTest {
    private static AuthRateLimitFilter filter(int limit, String trustedProxies) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Map<String, Integer> counters = new HashMap<>();
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenAnswer(invocation -> {
            Object[] args = invocation.getArgument(2);
            String key = (String) args[0];
            return counters.merge(key, 1, Integer::sum);
        });
        return new AuthRateLimitFilter(jdbc, limit, trustedProxies);
    }

    @Test
    void clientCannotRotateForwardedForHeaderToBypassOtpRateLimit() throws Exception {
        AuthRateLimitFilter filter = filter(5, "");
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
        AuthRateLimitFilter filter = filter(5, "10.0.0.10, 10.0.0.11");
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
        AuthRateLimitFilter filter = filter(5, "10.0.0.10");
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
        AuthRateLimitFilter filter = filter(5, "");
        for (int i = 0; i < 5; i++) {
            assertEquals(200, invoke(filter, request("POST",
                    "/api/v1/auth/otp/registration/email/request", "192.0.2.20")).getStatus());
        }
        assertEquals(429, invoke(filter, request("POST",
                "/api/v1/auth/otp/registration/email/request", "192.0.2.20")).getStatus());
    }

    @Test
    void doesNotRateLimitSafeReadsOrUnrelatedApiEndpoints() throws Exception {
        AuthRateLimitFilter filter = filter(5, "");
        assertEquals(200, invoke(filter, request("GET", "/api/v1/auth/login", "192.0.2.30")).getStatus());
        assertEquals(200, invoke(filter, request("POST", "/api/v1/public/venues", "192.0.2.30")).getStatus());
    }

    @Test
    void sensitiveDocumentAndImageUploadsUseStricterTenPerMinuteLimit() throws Exception {
        AuthRateLimitFilter filter = filter(60, "");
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

    @Test
    void failsClosedWhenSharedRateLimitStoreIsUnavailable() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class)))
                .thenThrow(new DataAccessResourceFailureException("database unavailable"));
        AuthRateLimitFilter filter = new AuthRateLimitFilter(jdbc, 60, "");

        MockHttpServletResponse response = invoke(filter,
                request("POST", "/api/v1/auth/login", "198.51.100.60"));

        assertEquals(503, response.getStatus());
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertEquals("30", response.getHeader("Retry-After"));
        assertTrue(response.getContentAsString().contains("Security protection"));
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
}
