package com.jnapanam.sportszone.identity.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "refresh_tokens")
public class RefreshToken {
    @Id private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "user_id") private User user;
    @Column(name = "token_hash", nullable = false, unique = true, length = 64) private String tokenHash;
    @Column(name = "expires_at", nullable = false) private Instant expiresAt;
    @Column(name = "revoked_at") private Instant revokedAt;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "device_signature_hash", length = 64) private String deviceSignatureHash;
    @Column(name = "device_name", length = 160) private String deviceName;
    @Column(name = "family_id", nullable = false) private UUID familyId;
    @Column(name = "family_expires_at", nullable = false) private Instant familyExpiresAt;

    protected RefreshToken() {}

    /** Compatibility constructor for isolated fixtures; production issuance supplies a family explicitly. */
    public RefreshToken(User user, String tokenHash, Instant expiresAt) {
        this(user, tokenHash, expiresAt, null, null, UUID.randomUUID(), expiresAt);
    }

    /** Compatibility constructor for isolated fixtures; production issuance supplies a family explicitly. */
    public RefreshToken(User user, String tokenHash, Instant expiresAt, String deviceSignatureHash, String deviceName) {
        this(user, tokenHash, expiresAt, deviceSignatureHash, deviceName, UUID.randomUUID(), expiresAt);
    }

    public RefreshToken(User user, String tokenHash, Instant expiresAt, String deviceSignatureHash,
            String deviceName, UUID familyId, Instant familyExpiresAt) {
        this.id = UUID.randomUUID();
        this.user = user;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
        this.createdAt = Instant.now();
        this.deviceSignatureHash = deviceSignatureHash;
        this.deviceName = deviceName;
        this.familyId = familyId;
        this.familyExpiresAt = familyExpiresAt;
    }

    public User getUser() { return user; }
    public String getDeviceSignatureHash() { return deviceSignatureHash; }
    public String getDeviceName() { return deviceName; }
    public UUID getFamilyId() { return familyId; }
    public Instant getFamilyExpiresAt() { return familyExpiresAt; }
    public boolean isRevoked() { return revokedAt != null; }
    public boolean isUsable() {
        Instant now = Instant.now();
        return revokedAt == null && expiresAt.isAfter(now) && familyExpiresAt.isAfter(now);
    }
    public void revoke() { if (revokedAt == null) this.revokedAt = Instant.now(); }
}
