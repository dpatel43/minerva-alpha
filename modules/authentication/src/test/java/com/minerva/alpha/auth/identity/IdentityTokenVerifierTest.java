package com.minerva.alpha.auth.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.minerva.alpha.auth.AuthProperties;
import com.minerva.alpha.auth.testing.FakeIdentityProvider;
import com.minerva.alpha.common.error.AuthenticationFailedException;
import com.minerva.alpha.common.error.UpstreamUnavailableException;

class IdentityTokenVerifierTest {

    private static final String GOOGLE_CLIENT = "test-google-client.apps.googleusercontent.com";
    private static final String APPLE_CLIENT = "dev.minervaims.minervaalpha";

    private static FakeIdentityProvider idp;
    private static GoogleIdentityTokenVerifier google;
    private static AppleIdentityTokenVerifier apple;

    @BeforeAll
    static void startIdentityProvider() {
        idp = FakeIdentityProvider.start();
        AuthProperties properties = properties(idp.jwkSetUri());
        google = new GoogleIdentityTokenVerifier(properties);
        apple = new AppleIdentityTokenVerifier(properties);
    }

    @AfterAll
    static void stopIdentityProvider() {
        idp.close();
    }

    static AuthProperties properties(String jwkSetUri) {
        return new AuthProperties("minerva-alpha", Duration.ofMinutes(15), Duration.ofDays(30),
                new AuthProperties.Jwt(null, null, "k", true),
                new AuthProperties.Google(List.of(GOOGLE_CLIENT, " "), jwkSetUri,
                        List.of(FakeIdentityProvider.GOOGLE_ISSUER, "accounts.google.com")),
                new AuthProperties.Apple(List.of(APPLE_CLIENT), jwkSetUri, FakeIdentityProvider.APPLE_ISSUER));
    }

    @Nested
    class Google {

        @Test
        void acceptsValidTokenAndNormalisesEmail() {
            String token = idp.googleToken(GOOGLE_CLIENT)
                    .subject("google-sub-1")
                    .email("Jane.Doe@Example.com", true)
                    .name("Jane Doe")
                    .build();

            VerifiedIdentity identity = google.verify(token, null);

            assertThat(identity).isEqualTo(new VerifiedIdentity(
                    IdentityProvider.GOOGLE, "google-sub-1", "jane.doe@example.com", true, "Jane Doe"));
        }

        @Test
        void acceptsIssuerWithoutScheme() {
            String token = idp.googleToken(GOOGLE_CLIENT).issuer("accounts.google.com").build();

            assertThat(google.verify(token, null).provider()).isEqualTo(IdentityProvider.GOOGLE);
        }

        @Test
        void unverifiedEmailIsReportedAsUnverified() {
            String token = idp.googleToken(GOOGLE_CLIENT).email("x@example.com", false).build();

            assertThat(google.verify(token, null).emailVerified()).isFalse();
        }

        @Test
        void rejectsWrongAudience() {
            String token = idp.googleToken("someone-elses-client").build();

            assertThatThrownBy(() -> google.verify(token, null)).isInstanceOf(AuthenticationFailedException.class);
        }

        @Test
        void rejectsBlankAudienceEvenThoughBlankWasConfigured() {
            String token = idp.googleToken(" ").build();

            assertThatThrownBy(() -> google.verify(token, null)).isInstanceOf(AuthenticationFailedException.class);
        }

        @Test
        void rejectsWrongIssuer() {
            String token = idp.googleToken(GOOGLE_CLIENT).issuer("https://evil.example.com").build();

            assertThatThrownBy(() -> google.verify(token, null)).isInstanceOf(AuthenticationFailedException.class);
        }

        @Test
        void rejectsAppleTokenPresentedAsGoogle() {
            String token = idp.appleToken(GOOGLE_CLIENT).build();

            assertThatThrownBy(() -> google.verify(token, null)).isInstanceOf(AuthenticationFailedException.class);
        }

        @Test
        void rejectsExpiredToken() {
            String token = idp.googleToken(GOOGLE_CLIENT).expiresAt(Instant.now().minus(Duration.ofHours(1))).build();

            assertThatThrownBy(() -> google.verify(token, null)).isInstanceOf(AuthenticationFailedException.class);
        }

        @Test
        void rejectsBadSignature() {
            String token = idp.googleToken(GOOGLE_CLIENT).signedWithUnpublishedKey().build();

            assertThatThrownBy(() -> google.verify(token, null)).isInstanceOf(AuthenticationFailedException.class);
        }

        @Test
        void rejectsGarbage() {
            assertThatThrownBy(() -> google.verify("not-a-jwt", null))
                    .isInstanceOf(AuthenticationFailedException.class);
        }

        @Test
        void unreachableKeyEndpointIsUpstreamFailure() {
            GoogleIdentityTokenVerifier offline =
                    new GoogleIdentityTokenVerifier(properties("http://127.0.0.1:1/jwks"));
            String token = idp.googleToken(GOOGLE_CLIENT).build();

            assertThatThrownBy(() -> offline.verify(token, null)).isInstanceOf(UpstreamUnavailableException.class);
        }
    }

    @Nested
    class Apple {

        private static final String RAW_NONCE = "raw-nonce-123";

        @Test
        void acceptsValidTokenWithMatchingNonceAndStringBooleans() {
            String token = idp.appleToken(APPLE_CLIENT)
                    .subject("apple-sub-1")
                    .email("abc@privaterelay.appleid.com", "true")
                    .nonceClaim(AppleIdentityTokenVerifier.sha256Hex(RAW_NONCE))
                    .build();

            VerifiedIdentity identity = apple.verify(token, RAW_NONCE);

            assertThat(identity).isEqualTo(new VerifiedIdentity(
                    IdentityProvider.APPLE, "apple-sub-1", "abc@privaterelay.appleid.com", true, null));
        }

        @Test
        void acceptsTokenWithoutEmail() {
            String token = idp.appleToken(APPLE_CLIENT)
                    .nonceClaim(AppleIdentityTokenVerifier.sha256Hex(RAW_NONCE))
                    .build();

            VerifiedIdentity identity = apple.verify(token, RAW_NONCE);

            assertThat(identity.email()).isNull();
            assertThat(identity.emailVerified()).isFalse();
        }

        @Test
        void rejectsNonceMismatch() {
            String token = idp.appleToken(APPLE_CLIENT)
                    .nonceClaim(AppleIdentityTokenVerifier.sha256Hex("another-nonce"))
                    .build();

            assertThatThrownBy(() -> apple.verify(token, RAW_NONCE))
                    .isInstanceOf(AuthenticationFailedException.class)
                    .hasMessageContaining("nonce");
        }

        @Test
        void rejectsMissingNonce() {
            String token = idp.appleToken(APPLE_CLIENT)
                    .nonceClaim(AppleIdentityTokenVerifier.sha256Hex(RAW_NONCE))
                    .build();

            assertThatThrownBy(() -> apple.verify(token, null)).isInstanceOf(AuthenticationFailedException.class);
        }

        @Test
        void rejectsRawNonceInClaim() {
            String token = idp.appleToken(APPLE_CLIENT).nonceClaim(RAW_NONCE).build();

            assertThatThrownBy(() -> apple.verify(token, RAW_NONCE))
                    .isInstanceOf(AuthenticationFailedException.class);
        }

        @Test
        void rejectsWrongAudience() {
            String token = idp.appleToken("com.other.app")
                    .nonceClaim(AppleIdentityTokenVerifier.sha256Hex(RAW_NONCE))
                    .build();

            assertThatThrownBy(() -> apple.verify(token, RAW_NONCE))
                    .isInstanceOf(AuthenticationFailedException.class);
        }

        @Test
        void rejectsGoogleTokenPresentedAsApple() {
            String token = idp.googleToken(APPLE_CLIENT)
                    .nonceClaim(AppleIdentityTokenVerifier.sha256Hex(RAW_NONCE))
                    .build();

            assertThatThrownBy(() -> apple.verify(token, RAW_NONCE))
                    .isInstanceOf(AuthenticationFailedException.class);
        }
    }
}
