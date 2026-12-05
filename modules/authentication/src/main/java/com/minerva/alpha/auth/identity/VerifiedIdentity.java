package com.minerva.alpha.auth.identity;

/**
 * The trusted facts extracted from a provider ID token after its signature and claims were verified.
 *
 * @param email lower-cased; may be null (Apple only sends it on the first sign-in)
 * @param name  may be null (Apple never puts the name in the token)
 */
public record VerifiedIdentity(
        IdentityProvider provider,
        String subject,
        String email,
        boolean emailVerified,
        String name) {
}
