package com.jnapanam.sportszone.identity.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.jnapanam.sportszone.identity.dto.RefreshRequest;
import com.jnapanam.sportszone.identity.dto.TokenResponse;
import com.jnapanam.sportszone.identity.model.RefreshToken;
import com.jnapanam.sportszone.identity.model.User;
import com.jnapanam.sportszone.identity.repository.RefreshTokenRepository;
import com.jnapanam.sportszone.identity.repository.RoleRepository;
import com.jnapanam.sportszone.identity.repository.UserRepository;
import com.jnapanam.sportszone.notification.service.NotificationService;
import com.jnapanam.sportszone.security.TokenService;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

class AuthServiceRefreshTokenFamilyTest {
    private final UserRepository users = mock(UserRepository.class);
    private final RoleRepository roles = mock(RoleRepository.class);
    private final RefreshTokenRepository refreshTokens = mock(RefreshTokenRepository.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private final AuthenticationManager authentication = mock(AuthenticationManager.class);
    private final TokenService tokens = mock(TokenService.class);
    private final MfaService mfa = mock(MfaService.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final AuthService service = new AuthService(users, roles, refreshTokens, passwords,
            authentication, tokens, mfa, notifications);
    private final User user = mock(User.class);
    private final UUID familyId = UUID.randomUUID();
    private final Instant familyExpiry = Instant.now().plusSeconds(20 * 86400L);

    @BeforeEach
    void activeUser() {
        when(user.isActive()).thenReturn(true);
    }

    @Test
    void successfulRefreshRotatesTokenInsideTheSameBoundedFamily() {
        RefreshToken current = new RefreshToken(user, "stored-hash",
                Instant.now().plusSeconds(3600), null, "Android", familyId, familyExpiry);
        when(refreshTokens.findByTokenHashForUpdate("presented-hash")).thenReturn(Optional.of(current));
        when(tokens.hash("presented-refresh")).thenReturn("presented-hash");
        when(tokens.newRefreshToken()).thenReturn("replacement-refresh");
        when(tokens.hash("replacement-refresh")).thenReturn("replacement-hash");
        when(tokens.refreshExpiry(familyExpiry)).thenReturn(Instant.now().plusSeconds(14 * 86400L));
        when(tokens.createAccessToken(user)).thenReturn(new TokenService.AccessToken("access-jwt", Instant.now().plusSeconds(900)));
        TokenResponse expected = new TokenResponse("Bearer", "access-jwt", Instant.now().plusSeconds(900), "replacement-refresh");
        when(tokens.response(any(TokenService.AccessToken.class), eq("replacement-refresh"))).thenReturn(expected);
        when(refreshTokens.save(any(RefreshToken.class))).thenAnswer(invocation -> invocation.getArgument(0));

        TokenResponse result = service.refresh(new RefreshRequest("presented-refresh", null));

        assertSame(expected, result);
        assertTrue(current.isRevoked());
        org.mockito.ArgumentCaptor<RefreshToken> issued = org.mockito.ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokens).save(issued.capture());
        assertEquals(familyId, issued.getValue().getFamilyId());
        assertEquals(familyExpiry, issued.getValue().getFamilyExpiresAt());
        verify(refreshTokens, never()).revokeActiveFamily(any());
    }

    @Test
    void replayOfRevokedRefreshTokenRevokesEveryActiveFamilyDescendant() {
        RefreshToken replayed = new RefreshToken(user, "stored-hash",
                Instant.now().plusSeconds(3600), null, null, familyId, familyExpiry);
        replayed.revoke();
        when(tokens.hash("replayed-refresh")).thenReturn("stored-hash");
        when(refreshTokens.findByTokenHashForUpdate("stored-hash")).thenReturn(Optional.of(replayed));

        assertThrows(com.jnapanam.sportszone.common.exception.UnauthorizedException.class,
                () -> service.refresh(new RefreshRequest("replayed-refresh", null)));

        verify(refreshTokens).revokeActiveFamily(familyId);
        verify(refreshTokens, never()).save(any(RefreshToken.class));
    }

    @Test
    void deviceBindingMismatchRevokesTheSessionFamily() {
        RefreshToken current = new RefreshToken(user, "stored-hash",
                Instant.now().plusSeconds(3600), "expected-device-hash", "Android", familyId, familyExpiry);
        when(tokens.hash("presented-refresh")).thenReturn("stored-hash");
        when(tokens.hash("other-device")).thenReturn("other-device-hash");
        when(refreshTokens.findByTokenHashForUpdate("stored-hash")).thenReturn(Optional.of(current));

        assertThrows(com.jnapanam.sportszone.common.exception.UnauthorizedException.class,
                () -> service.refresh(new RefreshRequest("presented-refresh", "other-device")));

        verify(refreshTokens).revokeActiveFamily(familyId);
        verify(refreshTokens, never()).save(any(RefreshToken.class));
    }

    @Test
    void expiredRefreshFamilyIsRevokedAndCannotBeExtended() {
        RefreshToken expired = new RefreshToken(user, "stored-hash",
                Instant.now().plusSeconds(3600), null, null, familyId, Instant.now().minusSeconds(1));
        when(tokens.hash("expired-refresh")).thenReturn("stored-hash");
        when(refreshTokens.findByTokenHashForUpdate("stored-hash")).thenReturn(Optional.of(expired));

        assertThrows(com.jnapanam.sportszone.common.exception.UnauthorizedException.class,
                () -> service.refresh(new RefreshRequest("expired-refresh", null)));

        verify(refreshTokens).revokeActiveFamily(familyId);
        verify(refreshTokens, never()).save(any(RefreshToken.class));
    }

    @Test
    void logoutRevokesTheEntireRefreshTokenFamily() {
        RefreshToken current = new RefreshToken(user, "stored-hash",
                Instant.now().plusSeconds(3600), null, null, familyId, familyExpiry);
        when(tokens.hash("logout-refresh")).thenReturn("stored-hash");
        when(refreshTokens.findByTokenHashForUpdate("stored-hash")).thenReturn(Optional.of(current));

        service.logout(new RefreshRequest("logout-refresh", null));

        verify(refreshTokens).revokeActiveFamily(familyId);
    }
}
