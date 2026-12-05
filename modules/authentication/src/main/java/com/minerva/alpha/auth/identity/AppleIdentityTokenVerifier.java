package com.minerva.alpha.auth.identity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import com.minerva.alpha.auth.AuthProperties;
import com.minerva.alpha.common.error.AuthenticationFailedException;

/**
 * Verifies Sign in with Apple identity tokens. The {@code aud} is the app's bundle ID (or a Services ID for web).
 *
 * <p>Replay protection: the client generates a random raw nonce, passes its SHA-256 (hex) to Apple, and sends the
 * raw nonce to us. Apple echoes the hash in the token's {@code nonce} claim, which must match.
 */
@Component
public class AppleIdentityTokenVerifier extends JwksIdentityTokenVerifier {

    public AppleIdentityTokenVerifier(AuthProperties properties) {
        super(properties.apple().jwkSetUri(), List.of(properties.apple().issuer()), properties.apple().clientIds());
    }

    @Override
    public IdentityProvider provider() {
        return IdentityProvider.APPLE;
    }

    @Override
    protected void checkNonce(Jwt jwt, String rawNonce) {
        if (rawNonce == null || rawNonce.isBlank()) {
            throw new AuthenticationFailedException("Apple sign-in requires a nonce");
        }
        String expected = sha256Hex(rawNonce);
        if (!MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.US_ASCII),
                String.valueOf(jwt.getClaimAsString("nonce")).getBytes(StandardCharsets.US_ASCII))) {
            throw new AuthenticationFailedException("Invalid APPLE ID token: nonce mismatch");
        }
    }

    @Override
    protected String name(Jwt jwt) {
        return null; // Apple never puts the name in the token; the client sends it on first sign-in.
    }

    static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
