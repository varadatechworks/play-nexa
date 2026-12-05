package com.jnapanam.sportszone.identity.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.jnapanam.sportszone.identity.dto.LoginRequest;
import com.jnapanam.sportszone.identity.dto.RefreshRequest;
import com.jnapanam.sportszone.identity.dto.TokenResponse;
import com.jnapanam.sportszone.identity.service.AuthService;
import com.jnapanam.sportszone.identity.service.RegistrationEmailOtpService;
import com.jnapanam.sportszone.identity.service.SmsOtpService;
import com.jnapanam.sportszone.security.CorsProperties;
import com.jnapanam.sportszone.security.WebSessionCookieService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.server.ResponseStatusException;

class WebSessionControllerTest {
    private final AuthService auth = mock(AuthService.class);
    private final RegistrationEmailOtpService emailOtp = mock(RegistrationEmailOtpService.class);
    private final SmsOtpService smsOtp = mock(SmsOtpService.class);
    private static WebSessionCookieService cookieService() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("production");
        return new WebSessionCookieService(
                new CorsProperties(List.of("https://portal.example.test")), environment);
    }
    private final WebSessionCookieService cookies = cookieService();
    private final WebSessionController controller = new WebSessionController(auth, emailOtp, smsOtp, cookies, true);
    private final TokenResponse issued = new TokenResponse("Bearer", "access-jwt",
            Instant.now().plusSeconds(900), "refresh-secret");

    private MockHttpServletRequest trustedRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Origin", "https://portal.example.test");
        return request;
    }

    @BeforeEach
    void resetMocks() {
        reset(auth, emailOtp, smsOtp);
    }

    @Test
    void browserLoginReturnsOnlyAccessTokenAndSetsHttpOnlyRefreshCookie() {
        when(auth.login(any(LoginRequest.class))).thenReturn(issued);
        MockHttpServletResponse response = new MockHttpServletResponse();

        var result = controller.login(new LoginRequest("admin@example.test", "password", null, null, null),
                trustedRequest(), response);

        assertEquals(HttpStatus.OK, result.getStatusCode());
        assertEquals("access-jwt", result.getBody().accessToken());
        assertNull(result.getBody().refreshToken());
        assertTrue(response.getHeader(HttpHeaders.SET_COOKIE).contains("HttpOnly"));
        assertTrue(response.getHeader(HttpHeaders.SET_COOKIE).contains("refresh-secret"));
    }

    @Test
    void browserRefreshUsesCookieAndRotatesItWithoutReturningSecret() {
        when(auth.refresh(any(RefreshRequest.class))).thenReturn(issued);
        MockHttpServletResponse response = new MockHttpServletResponse();

        var result = controller.refresh("presented-refresh", trustedRequest(), response);

        org.mockito.ArgumentCaptor<RefreshRequest> request = org.mockito.ArgumentCaptor.forClass(RefreshRequest.class);
        verify(auth).refresh(request.capture());
        assertEquals("presented-refresh", request.getValue().refreshToken());
        assertNull(request.getValue().deviceSignature());
        assertNull(result.getBody().refreshToken());
        assertTrue(response.getHeader(HttpHeaders.SET_COOKIE).contains("refresh-secret"));
    }

    @Test
    void browserLogoutRevokesCookieSessionAndExpiresCookie() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        var result = controller.logout("presented-refresh", trustedRequest(), response);

        verify(auth).logout(new RefreshRequest("presented-refresh", null));
        assertEquals(HttpStatus.NO_CONTENT, result.getStatusCode());
        assertTrue(response.getHeader(HttpHeaders.SET_COOKIE).contains("Max-Age=0"));
    }

    @Test
    void untrustedOrMissingOriginCannotUseCookieSessionEndpoints() {
        MockHttpServletRequest attacker = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        ResponseStatusException failure = assertThrows(ResponseStatusException.class,
                () -> controller.refresh("presented-refresh", attacker, response));

        assertEquals(403, failure.getStatusCode().value());
        verifyNoInteractions(auth);
    }
}
