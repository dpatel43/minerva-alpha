package com.minerva.alpha.auth.identity;

/**
 * Verifies an ID token issued by an external identity provider (signature, issuer, audience, expiry, nonce).
 */
public interface IdentityTokenVerifier {

    IdentityProvider provider();

    /**
     * @param idToken  the provider's ID token (JWT)
     * @param rawNonce the nonce the client generated for this sign-in, or null if the provider flow has none
     * @throws com.minerva.alpha.common.error.AuthenticationFailedException     if the token is not valid for us
     * @throws com.minerva.alpha.common.error.UpstreamUnavailableException if the provider's keys can't be fetched
     */
    VerifiedIdentity verify(String idToken, String rawNonce);
}
