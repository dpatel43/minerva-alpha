package com.minerva.alpha.auth.identity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import com.minerva.alpha.common.error.AuthenticationFailedException;
import com.minerva.alpha.common.error.UpstreamUnavailableException;

/**
 * Shared logic for providers that publish their signing keys as a JWK set (Google, Apple): RS256 signature via the
 * provider's JWKS (cached by Nimbus), expiry, issuer and audience checks.
 */
abstract class JwksIdentityTokenVerifier implements IdentityTokenVerifier {

    private static final Logger log = LoggerFactory.getLogger(JwksIdentityTokenVerifier.class);

    private final JwtDecoder decoder;

    JwksIdentityTokenVerifier(String jwkSetUri, Collection<String> issuers, Collection<String> configuredAudiences) {
        // An empty env var (e.g. GOOGLE_CLIENT_IDS=) can bind as [""]; ignore blanks.
        Set<String> audiences = configuredAudiences.stream()
                .filter(a -> a != null && !a.isBlank())
                .map(String::strip)
                .collect(Collectors.toUnmodifiableSet());
        if (audiences.isEmpty()) {
            log.warn("No client IDs configured for {} sign-in; every {} token will be rejected",
                    provider(), provider());
        }
        NimbusJwtDecoder nimbus = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
        validators.add(new JwtTimestampValidator());
        validators.add(new JwtClaimValidator<Object>(JwtClaimNames.ISS,
                iss -> iss != null && issuers.contains(iss.toString())));
        validators.add(new JwtClaimValidator<Collection<String>>(JwtClaimNames.AUD,
                aud -> aud != null && aud.stream().anyMatch(audiences::contains)));
        nimbus.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
        this.decoder = nimbus;
    }

    @Override
    public final VerifiedIdentity verify(String idToken, String rawNonce) {
        Jwt jwt;
        try {
            jwt = decoder.decode(idToken);
        } catch (BadJwtException e) {
            throw new AuthenticationFailedException("Invalid " + provider() + " ID token: " + e.getMessage(), e);
        } catch (JwtException e) {
            throw new UpstreamUnavailableException("Could not verify " + provider() + " ID token", e);
        }
        String subject = jwt.getSubject();
        if (subject == null || subject.isBlank()) {
            throw new AuthenticationFailedException("Invalid " + provider() + " ID token: missing sub");
        }
        checkNonce(jwt, rawNonce);
        String email = jwt.getClaimAsString("email");
        return new VerifiedIdentity(
                provider(),
                subject,
                email == null ? null : email.trim().toLowerCase(Locale.ROOT),
                email != null && isTrue(jwt.getClaims().get("email_verified")),
                name(jwt));
    }

    /** Provider-specific nonce rule. */
    protected abstract void checkNonce(Jwt jwt, String rawNonce);

    /** Display name from the token, if the provider includes one. */
    protected abstract String name(Jwt jwt);

    /** Apple sends booleans as strings ("true"); Google as JSON booleans. */
    private static boolean isTrue(Object value) {
        return Boolean.TRUE.equals(value) || "true".equalsIgnoreCase(String.valueOf(value));
    }
}
