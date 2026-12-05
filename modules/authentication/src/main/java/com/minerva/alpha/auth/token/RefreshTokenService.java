package com.minerva.alpha.auth.token;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.minerva.alpha.auth.AuthProperties;
import com.minerva.alpha.common.error.AuthenticationFailedException;

/**
 * Opaque refresh tokens with rotation and reuse detection.
 *
 * <p>Each refresh revokes the presented token and issues a new one in the same family. Presenting an already-revoked
 * token means it was stolen or replayed, so the whole family is revoked and the user must sign in again.
 */
@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);

    private final SecureRandom random = new SecureRandom();
    private final RefreshTokenRepository tokens;
    private final AuthProperties properties;
    private final Clock clock;

    RefreshTokenService(RefreshTokenRepository tokens, AuthProperties properties, Clock clock) {
        this.tokens = tokens;
        this.properties = properties;
        this.clock = clock;
    }

    /** Starts a new token family (a new sign-in). */
    @Transactional(propagation = Propagation.MANDATORY)
    public IssuedToken issueNewFamily(UUID userId) {
        return issue(userId, UUID.randomUUID());
    }

    /**
     * Validates and rotates {@code rawToken}.
     *
     * <p>Must run in a transaction that does not roll back on {@link AuthenticationFailedException}, so that a
     * family revoked on reuse stays revoked.
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = AuthenticationFailedException.class)
    public Rotation rotate(String rawToken) {
        Instant now = clock.instant();
        RefreshToken current = tokens.findByTokenHash(hash(rawToken))
                .orElseThrow(() -> new AuthenticationFailedException("Unknown refresh token"));
        if (current.isRevoked()) {
            int revoked = tokens.revokeFamily(current.getFamilyId(), now);
            log.warn("Refresh token reuse detected for user {}; revoked {} token(s) in family {}",
                    current.getUserId(), revoked, current.getFamilyId());
            throw new AuthenticationFailedException("Refresh token has been revoked");
        }
        if (current.isExpired(now)) {
            throw new AuthenticationFailedException("Refresh token has expired");
        }
        current.revoke(now);
        return new Rotation(current.getUserId(), issue(current.getUserId(), current.getFamilyId()));
    }

    /** Revokes the family of {@code rawToken} (logout). Unknown tokens are ignored. */
    @Transactional
    public void revokeFamilyOf(String rawToken) {
        tokens.findByTokenHash(hash(rawToken))
                .ifPresent(t -> tokens.revokeFamily(t.getFamilyId(), clock.instant()));
    }

    @Transactional
    public void revokeAllForUser(UUID userId) {
        tokens.revokeAllForUser(userId, clock.instant());
    }

    private IssuedToken issue(UUID userId, UUID familyId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.refreshTokenTtl());
        tokens.save(RefreshToken.create(userId, familyId, hash(raw), now, expiresAt));
        return new IssuedToken(raw, expiresAt);
    }

    static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public record Rotation(UUID userId, IssuedToken newToken) {
    }
}
