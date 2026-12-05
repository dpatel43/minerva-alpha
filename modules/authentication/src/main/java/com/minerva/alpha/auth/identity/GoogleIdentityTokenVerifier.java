package com.minerva.alpha.auth.identity;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import com.minerva.alpha.auth.AuthProperties;

/**
 * Verifies Google Sign-In ID tokens. The {@code aud} is the OAuth client ID the app signed in with (with
 * {@code @react-native-google-signin} that is the web client ID).
 */
@Component
public class GoogleIdentityTokenVerifier extends JwksIdentityTokenVerifier {

    public GoogleIdentityTokenVerifier(AuthProperties properties) {
        super(properties.google().jwkSetUri(), properties.google().issuers(), properties.google().clientIds());
    }

    @Override
    public IdentityProvider provider() {
        return IdentityProvider.GOOGLE;
    }

    @Override
    protected void checkNonce(Jwt jwt, String rawNonce) {
        // The native Google Sign-In SDKs don't use a nonce; nothing to check.
    }

    @Override
    protected String name(Jwt jwt) {
        return jwt.getClaimAsString("name");
    }
}
