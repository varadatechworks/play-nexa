package com.jnapanam.sportszone.identity.service;

import com.jnapanam.sportszone.common.exception.*;
import com.jnapanam.sportszone.identity.dto.*;
import com.jnapanam.sportszone.identity.model.*;
import com.jnapanam.sportszone.identity.repository.*;
import com.jnapanam.sportszone.security.TokenService;
import com.jnapanam.sportszone.notification.service.NotificationService;
import java.util.Locale;
import org.springframework.security.authentication.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    private final UserRepository users; private final RoleRepository roles; private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder; private final AuthenticationManager authenticationManager; private final TokenService tokens; private final MfaService mfa; private final NotificationService notifications;
    public AuthService(UserRepository users, RoleRepository roles, RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder, AuthenticationManager authenticationManager, TokenService tokens, MfaService mfa, NotificationService notifications) {
        this.users=users; this.roles=roles; this.refreshTokens=refreshTokens; this.passwordEncoder=passwordEncoder; this.authenticationManager=authenticationManager; this.tokens=tokens; this.mfa=mfa; this.notifications=notifications;
    }

    @Transactional
    public TokenResponse register(RegisterRequest request) { return register(request,null,null); }

    @Transactional
    public TokenResponse register(RegisterRequest request,String deviceSignature,String deviceName) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (users.existsByEmailIgnoreCase(email)) throw new ConflictException("An account already exists for this email");
        String mobile = request.mobile() == null || request.mobile().isBlank() ? null : request.mobile().replaceAll("[ -]", "");
        if (mobile != null && users.existsByMobile(mobile)) throw new ConflictException("An account already exists for this mobile number");
        Role customer = roles.findByName(RoleName.CUSTOMER).orElseThrow(() -> new IllegalStateException("CUSTOMER role is missing"));
        User user = users.save(new User(request.fullName().trim(), email, mobile, passwordEncoder.encode(request.password()), customer));
        notifications.welcome(user.getId(), user.getFullName());
        return issueTokens(user,deviceSignature,deviceName,java.util.UUID.randomUUID(),tokens.refreshFamilyExpiry());
    }

    public TokenResponse login(LoginRequest request) {
        String identifier=request.email().trim().toLowerCase(Locale.ROOT);
        User user=(identifier.matches("[0-9]{10}")?users.findByMobile(identifier):users.findByEmailIgnoreCase(identifier))
                .orElseThrow(()->new UnauthorizedException("Invalid credentials"));
        authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(user.getEmail(),request.password()));
        mfa.verifyOrChallenge(user, request.mfaCode());
        return issueTokens(user,request.deviceSignature(),request.deviceName(),java.util.UUID.randomUUID(),tokens.refreshFamilyExpiry());
    }

    @Transactional(noRollbackFor = UnauthorizedException.class)
    public TokenResponse refresh(RefreshRequest request) {
        RefreshToken stored = refreshTokens.findByTokenHashForUpdate(tokens.hash(request.refreshToken()))
                .orElseThrow(() -> new UnauthorizedException("Invalid refresh token"));

        // Reuse of any rotated token is treated as session-family compromise. Revoke
        // every active descendant; noRollbackFor is essential so this revocation commits.
        if (stored.isRevoked()) {
            refreshTokens.revokeActiveFamily(stored.getFamilyId());
            throw new UnauthorizedException("Refresh token reuse detected; sign in again");
        }
        if (!stored.isUsable() || !stored.getUser().isActive()) {
            refreshTokens.revokeActiveFamily(stored.getFamilyId());
            throw new UnauthorizedException("Refresh token expired or account is inactive");
        }
        if (stored.getDeviceSignatureHash() != null
                && (request.deviceSignature() == null
                || !stored.getDeviceSignatureHash().equals(tokens.hash(request.deviceSignature())))) {
            refreshTokens.revokeActiveFamily(stored.getFamilyId());
            throw new UnauthorizedException("Device verification failed; sign in again");
        }

        stored.revoke();
        return issueTokens(stored.getUser(), request.deviceSignature(), stored.getDeviceName(),
                stored.getFamilyId(), stored.getFamilyExpiresAt());
    }

    @Transactional
    public void logout(RefreshRequest request) {
        refreshTokens.findByTokenHashForUpdate(tokens.hash(request.refreshToken()))
                .ifPresent(stored -> refreshTokens.revokeActiveFamily(stored.getFamilyId()));
    }

    private TokenResponse issueTokens(User user, String deviceSignature, String deviceName,
            java.util.UUID familyId, java.time.Instant familyExpiresAt) {
        String rawRefresh = tokens.newRefreshToken();
        java.time.Instant refreshExpiry = tokens.refreshExpiry(familyExpiresAt);
        refreshTokens.save(new RefreshToken(user, tokens.hash(rawRefresh), refreshExpiry,
                deviceSignature == null || deviceSignature.isBlank() ? null : tokens.hash(deviceSignature),
                deviceName, familyId, familyExpiresAt));
        return tokens.response(tokens.createAccessToken(user), rawRefresh);
    }
}
