package com.minerva.alpha.auth.token;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import com.minerva.alpha.auth.AuthProperties;
import com.minerva.alpha.auth.user.User;
import com.minerva.alpha.common.plan.PlanTier;

/**
 * Issues short-lived Minerva Alpha access tokens (RS256 JWT).
 *
 * <p>Claims: {@code sub} = user id, {@code plan} = current plan tier, {@code roles} = granted roles.
 */
@Service
public class AccessTokenService {

    public static final String CLAIM_PLAN = "plan";
    public static final String CLAIM_ROLES = "roles";

    private final JwtEncoder encoder;
    private final AuthProperties properties;
    private final Clock clock;

    AccessTokenService(JwtEncoder encoder, AuthProperties properties, Clock clock) {
        this.encoder = encoder;
        this.properties = properties;
        this.clock = clock;
    }

    public IssuedToken issue(User user, PlanTier plan) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.accessTokenTtl());
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.issuer())
                .subject(user.getId().toString())
                .id(UUID.randomUUID().toString())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim(CLAIM_PLAN, plan.name())
                .claim(CLAIM_ROLES, List.copyOf(user.getRoles()))
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        String value = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(value, expiresAt);
    }
}
