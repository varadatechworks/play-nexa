package com.jnapanam.sportszone.identity.service;

import com.jnapanam.sportszone.common.exception.MfaChallengeRequiredException;
import com.jnapanam.sportszone.common.exception.UnauthorizedException;
import com.jnapanam.sportszone.identity.model.RoleName;
import com.jnapanam.sportszone.identity.model.User;
import com.jnapanam.sportszone.tenancy.TenantContext;
import com.jnapanam.sportszone.tenancy.TenantContextHolder;
import com.jnapanam.sportszone.notification.model.Notification;
import com.jnapanam.sportszone.notification.model.NotificationChannel;
import com.jnapanam.sportszone.notification.provider.NotificationProviderRegistry;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MfaService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final long LOCKOUT_SECONDS = 15 * 60L;
    private static final long RESEND_COOLDOWN_SECONDS = 60L;

    @Value("${app.security.privileged-mfa-required:true}")
    boolean required;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final NotificationProviderRegistry providers;
    private final boolean localConsoleMfa;

    public MfaService(JdbcTemplate jdbc, PasswordEncoder encoder, NotificationProviderRegistry providers,
            @Value("${app.security.local-console-mfa:false}") boolean localConsoleMfa,
            Environment environment) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.providers = providers;
        if (localConsoleMfa && (!environment.acceptsProfiles(Profiles.of("local"))
                || environment.acceptsProfiles(Profiles.of("prod", "production", "uat", "test")))) {
            throw new IllegalStateException("Console MFA is allowed only with the local profile");
        }
        this.localConsoleMfa = localConsoleMfa;
    }

    public boolean privileged(User user) {
        if (user.getRoles().stream().anyMatch(role -> role.getName() == RoleName.SUPER_ADMIN)) return true;
        TenantContext tenant = TenantContextHolder.get();
        if (tenant != null) {
            Integer count = jdbc.queryForObject("select count(*) from playnexa_tenant_memberships "
                            + "where tenant_id=? and user_id=? and membership_status='ACTIVE' and role in ('OWNER','ADMIN')",
                    Integer.class, tenant.tenantId(), user.getId());
            return count != null && count > 0;
        }
        return user.getRoles().stream().anyMatch(role -> role.getName() == RoleName.ADMIN);
    }

    @Transactional(noRollbackFor = {MfaChallengeRequiredException.class, UnauthorizedException.class,
            ResponseStatusException.class})
    public void verifyOrChallenge(User user, String code) {
        if (!required || !privileged(user)) return;
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select enabled,challenge_hash,challenge_expires_at,failed_attempts,locked_until,updated_at "
                        + "from privileged_mfa where user_id=? for update",
                user.getId());
        if (rows.isEmpty()) {
            jdbc.update("insert into privileged_mfa(id,user_id,enabled) values(?,?,true)",
                    UUID.randomUUID(), user.getId());
            challenge(user);
            throw new MfaChallengeRequiredException();
        }

        Map<String, Object> row = rows.get(0);
        if (!Boolean.TRUE.equals(row.get("enabled"))) return;
        Instant now = Instant.now();
        Instant lockedUntil = instant(row.get("locked_until"));
        if (lockedUntil != null && now.isBefore(lockedUntil)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many verification attempts. Try again later.");
        }

        String hash = (String) row.get("challenge_hash");
        Instant expiresAt = instant(row.get("challenge_expires_at"));
        if (code == null || code.isBlank()) {
            Instant updatedAt = instant(row.get("updated_at"));
            if (hash != null && expiresAt != null && expiresAt.isAfter(now)
                    && updatedAt != null && updatedAt.isAfter(now.minusSeconds(RESEND_COOLDOWN_SECONDS))) {
                throw new MfaChallengeRequiredException();
            }
            challenge(user);
            throw new MfaChallengeRequiredException();
        }
        if (hash == null || expiresAt == null || !now.isBefore(expiresAt))
            throw new UnauthorizedException("Invalid or expired MFA code");

        if (!code.matches("[0-9]{6}") || !encoder.matches(code, hash)) {
            int attempts = row.get("failed_attempts") instanceof Number number ? number.intValue() : 0;
            int nextAttempt = attempts + 1;
            if (nextAttempt >= MAX_FAILED_ATTEMPTS) {
                jdbc.update("update privileged_mfa set challenge_hash=null,challenge_expires_at=null,"
                                + "failed_attempts=0,locked_until=?,updated_at=now() where user_id=?",
                        Timestamp.from(now.plusSeconds(LOCKOUT_SECONDS)), user.getId());
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                        "Too many verification attempts. Try again in 15 minutes.");
            }
            jdbc.update("update privileged_mfa set failed_attempts=?,updated_at=now() where user_id=?",
                    nextAttempt, user.getId());
            throw new UnauthorizedException("Invalid MFA code");
        }

        jdbc.update("update privileged_mfa set challenge_hash=null,challenge_expires_at=null,"
                        + "failed_attempts=0,locked_until=null,updated_at=now() where user_id=?",
                user.getId());
    }

    private void challenge(User user) {
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        String hash = encoder.encode(code);
        Notification email = new Notification(user, NotificationChannel.EMAIL, "SECURITY",
                "Your arena sign-in verification code",
                "Your verification code is " + code + ". It expires in 10 minutes.");
        if (!localConsoleMfa) {
            try {
                providers.provider(NotificationChannel.EMAIL).send(email);
            } catch (Exception providerFailure) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Verification email is temporarily unavailable. Please try again.");
            }
        }
        jdbc.update("update privileged_mfa set challenge_hash=?,challenge_expires_at=?,"
                        + "failed_attempts=0,locked_until=null,updated_at=now() where user_id=?",
                hash, Timestamp.from(Instant.now().plusSeconds(600)), user.getId());
        if (localConsoleMfa) System.out.println("[LOCAL TEST ONLY] MFA code for " + user.getEmail() + ": " + code);
    }

    private static Instant instant(Object value) {
        if (value instanceof Timestamp timestamp) return timestamp.toInstant();
        if (value instanceof Instant instant) return instant;
        return null;
    }
}
