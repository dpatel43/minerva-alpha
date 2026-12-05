package com.minerva.alpha.auth;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/**
 * Configuration under {@code minerva-alpha.auth.*}.
 */
@ConfigurationProperties("minerva-alpha.auth")
public record AuthProperties(
        @DefaultValue("minerva-alpha") String issuer,
        @DefaultValue("15m") Duration accessTokenTtl,
        @DefaultValue("30d") Duration refreshTokenTtl,
        @DefaultValue Jwt jwt,
        @DefaultValue Google google,
        @DefaultValue Apple apple) {

    /**
     * Keys used to sign our own access tokens (RS256, PEM files).
     *
     * @param privateKeyLocation PEM private key, PKCS#8 ({@code BEGIN PRIVATE KEY}) or PKCS#1
     *                           ({@code BEGIN RSA PRIVATE KEY})
     * @param publicKeyLocation  X.509 PEM public key; optional, derived from the private key when not set
     * @param keyId              {@code kid} header value
     * @param allowEphemeralKeys if no key locations are configured, generate a throwaway key pair at startup
     *                           (dev/test only; tokens become invalid on restart)
     */
    public record Jwt(
            Resource privateKeyLocation,
            Resource publicKeyLocation,
            @DefaultValue("minerva-alpha-1") String keyId,
            @DefaultValue("false") boolean allowEphemeralKeys) {
    }

    /**
     * @param clientIds  OAuth client IDs (web, iOS, Android) whose ID tokens we accept as {@code aud}
     * @param jwkSetUri  Google's signing keys
     * @param issuers    accepted {@code iss} values
     */
    public record Google(
            @DefaultValue List<String> clientIds,
            @DefaultValue("https://www.googleapis.com/oauth2/v3/certs") String jwkSetUri,
            @DefaultValue({"https://accounts.google.com", "accounts.google.com"}) List<String> issuers) {
    }

    /**
     * @param clientIds app bundle IDs (and Services IDs for web) whose identity tokens we accept as {@code aud}
     * @param jwkSetUri Apple's signing keys
     * @param issuer    accepted {@code iss} value
     */
    public record Apple(
            @DefaultValue List<String> clientIds,
            @DefaultValue("https://appleid.apple.com/auth/keys") String jwkSetUri,
            @DefaultValue("https://appleid.apple.com") String issuer) {
    }
}
