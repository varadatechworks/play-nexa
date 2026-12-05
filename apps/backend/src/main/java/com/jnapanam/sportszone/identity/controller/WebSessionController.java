package com.jnapanam.sportszone.identity.controller;

import com.jnapanam.sportszone.common.exception.UnauthorizedException;
import com.jnapanam.sportszone.identity.dto.LoginRequest;
import com.jnapanam.sportszone.identity.dto.RefreshRequest;
import com.jnapanam.sportszone.identity.dto.RegisterRequest;
import com.jnapanam.sportszone.identity.dto.TokenResponse;
import com.jnapanam.sportszone.identity.service.AuthService;
import com.jnapanam.sportszone.identity.service.RegistrationEmailOtpService;
import com.jnapanam.sportszone.identity.service.SmsOtpService;
import com.jnapanam.sportszone.security.WebSessionCookieService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/auth/web")
@SecurityRequirements
public class WebSessionController {
    private final AuthService auth;
    private final RegistrationEmailOtpService emailOtp;
    private final SmsOtpService smsOtp;
    private final WebSessionCookieService cookies;
    private final boolean mobileOtpEnabled;

    public WebSessionController(AuthService auth, RegistrationEmailOtpService emailOtp,
            SmsOtpService smsOtp, WebSessionCookieService cookies,
            @Value("${app.security.mobile-otp-enabled:false}") boolean mobileOtpEnabled) {
        this.auth = auth;
        this.emailOtp = emailOtp;
        this.smsOtp = smsOtp;
        this.cookies = cookies;
        this.mobileOtpEnabled = mobileOtpEnabled;
    }

    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest, HttpServletResponse response) {
        cookies.requireTrustedOrigin(httpRequest);
        TokenResponse tokens = auth.login(request);
        cookies.writeRefreshCookie(response, tokens);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(cookies.withoutRefreshToken(tokens));
    }

    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refresh(
            @CookieValue(name = WebSessionCookieService.COOKIE_NAME, required = false) String refreshToken,
            HttpServletRequest request, HttpServletResponse response) {
        cookies.requireTrustedOrigin(request);
        if (refreshToken == null || refreshToken.isBlank())
            throw new UnauthorizedException("Web session expired; sign in again");
        TokenResponse tokens = auth.refresh(new RefreshRequest(refreshToken, null));
        cookies.writeRefreshCookie(response, tokens);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(cookies.withoutRefreshToken(tokens));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @CookieValue(name = WebSessionCookieService.COOKIE_NAME, required = false) String refreshToken,
            HttpServletRequest request, HttpServletResponse response) {
        cookies.requireTrustedOrigin(request);
        if (refreshToken != null && !refreshToken.isBlank()) auth.logout(new RefreshRequest(refreshToken, null));
        cookies.clearRefreshCookie(response);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/registration/email/verify")
    public ResponseEntity<TokenResponse> registerWithEmailOtp(
            @Valid @RequestBody SmsOtpController.EmailRegistrationVerifyRequest request,
            HttpServletRequest httpRequest, HttpServletResponse response) {
        cookies.requireTrustedOrigin(httpRequest);
        emailOtp.verify(request.email(), request.otp());
        RegisterRequest payload = new RegisterRequest(request.fullName(), request.email(),
                request.mobile(), request.password());
        TokenResponse tokens = auth.register(payload, request.deviceSignature(), request.deviceName());
        cookies.writeRefreshCookie(response, tokens);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(cookies.withoutRefreshToken(tokens));
    }

    @PostMapping("/registration/sms/verify")
    public ResponseEntity<TokenResponse> registerWithSmsOtp(
            @Valid @RequestBody SmsOtpController.RegistrationOtpVerifyRequest request,
            HttpServletRequest httpRequest, HttpServletResponse response) {
        cookies.requireTrustedOrigin(httpRequest);
        if (!mobileOtpEnabled)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Mobile OTP is disabled; use email verification");
        smsOtp.verifyRegistration(request.mobile(), request.otp());
        RegisterRequest payload = new RegisterRequest(request.fullName(), request.email(),
                request.mobile(), request.password());
        TokenResponse tokens = auth.register(payload, request.deviceSignature(), request.deviceName());
        cookies.writeRefreshCookie(response, tokens);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(cookies.withoutRefreshToken(tokens));
    }
}
