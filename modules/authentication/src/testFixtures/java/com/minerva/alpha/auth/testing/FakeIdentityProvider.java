package com.minerva.alpha.auth.testing;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

/**
 * Stands in for Google / Apple in tests: serves a JWK set over local HTTP and mints ID tokens signed with the
 * matching private key (or, on request, with a key it does not publish).
 */
public final class FakeIdentityProvider implements AutoCloseable {

    public static final String GOOGLE_ISSUER = "https://accounts.google.com";
    public static final String APPLE_ISSUER = "https://appleid.apple.com";

    private final RSAKey signingKey;
    private final RSAKey unpublishedKey;
    private final HttpServer server;

    private FakeIdentityProvider() throws IOException, JOSEException {
        this.signingKey = new RSAKeyGenerator(2048).keyID("fake-idp-key").generate();
        this.unpublishedKey = new RSAKeyGenerator(2048).keyID("fake-idp-key").generate();
        byte[] jwks = new JWKSet(signingKey.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/jwks", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, jwks.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(jwks);
            }
        });
        server.start();
    }

    public static FakeIdentityProvider start() {
        try {
            return new FakeIdentityProvider();
        } catch (IOException | JOSEException e) {
            throw new IllegalStateException("Could not start fake identity provider", e);
        }
    }

    public String jwkSetUri() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/jwks";
    }

    /** A valid-looking Google ID token for {@code audience}; customise it with the builder. */
    public TokenBuilder googleToken(String audience) {
        return new TokenBuilder(GOOGLE_ISSUER, audience);
    }

    /** A valid-looking Apple identity token for {@code audience}; customise it with the builder. */
    public TokenBuilder appleToken(String audience) {
        return new TokenBuilder(APPLE_ISSUER, audience);
    }

    @Override
    public void close() {
        server.stop(0);
    }

    public final class TokenBuilder {
        private final Map<String, Object> claims = new LinkedHashMap<>();
        private Instant expiresAt = Instant.now().plus(1, ChronoUnit.HOURS);
        private boolean signWithUnpublishedKey;

        private TokenBuilder(String issuer, String audience) {
            claims.put("iss", issuer);
            claims.put("aud", List.of(audience));
            claims.put("sub", UUID.randomUUID().toString());
        }

        public TokenBuilder issuer(String issuer) {
            claims.put("iss", issuer);
            return this;
        }

        public TokenBuilder subject(String subject) {
            claims.put("sub", subject);
            return this;
        }

        public TokenBuilder email(String email, Object emailVerified) {
            claims.put("email", email);
            claims.put("email_verified", emailVerified);
            return this;
        }

        public TokenBuilder name(String name) {
            claims.put("name", name);
            return this;
        }

        /** Sets the {@code nonce} claim to exactly this value (Apple expects the SHA-256 hex of the raw nonce). */
        public TokenBuilder nonceClaim(String nonce) {
            claims.put("nonce", nonce);
            return this;
        }

        public TokenBuilder expiresAt(Instant expiresAt) {
            this.expiresAt = expiresAt;
            return this;
        }

        public TokenBuilder signedWithUnpublishedKey() {
            this.signWithUnpublishedKey = true;
            return this;
        }

        public String build() {
            Instant issuedAt = expiresAt.minus(1, ChronoUnit.HOURS);
            JWTClaimsSet.Builder set = new JWTClaimsSet.Builder()
                    .issueTime(Date.from(issuedAt))
                    .expirationTime(Date.from(expiresAt));
            claims.forEach(set::claim);
            RSAKey key = signWithUnpublishedKey ? unpublishedKey : signingKey;
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), set.build());
            try {
                jwt.sign(new RSASSASigner(key));
            } catch (JOSEException e) {
                throw new IllegalStateException(e);
            }
            return jwt.serialize();
        }
    }
}
