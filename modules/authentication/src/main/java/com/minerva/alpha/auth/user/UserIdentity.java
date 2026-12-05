package com.minerva.alpha.auth.user;

import java.time.Instant;
import java.util.UUID;

import com.minerva.alpha.auth.identity.IdentityProvider;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A Google or Apple account linked to a {@link User}, keyed by the provider's stable subject id.
 */
@Entity
@Table(name = "user_identities")
public class UserIdentity {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false)
    private IdentityProvider provider;

    @Column(name = "provider_subject", nullable = false)
    private String providerSubject;

    @Column(name = "email")
    private String email;

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "last_login_at", nullable = false)
    private Instant lastLoginAt;

    protected UserIdentity() {
    }

    public static UserIdentity link(UUID userId, IdentityProvider provider, String subject, String email,
            boolean emailVerified, Instant now) {
        UserIdentity i = new UserIdentity();
        i.id = UUID.randomUUID();
        i.userId = userId;
        i.provider = provider;
        i.providerSubject = subject;
        i.email = email;
        i.emailVerified = emailVerified;
        i.createdAt = now;
        i.lastLoginAt = now;
        return i;
    }

    /** Records a sign-in. Apple only sends the email on the first sign-in, so a missing email keeps the old one. */
    public void recordLogin(String email, boolean emailVerified, Instant now) {
        if (email != null) {
            this.email = email;
            this.emailVerified = emailVerified;
        }
        this.lastLoginAt = now;
    }

    public UUID getUserId() {
        return userId;
    }

    public IdentityProvider getProvider() {
        return provider;
    }

    public String getEmail() {
        return email;
    }
}
