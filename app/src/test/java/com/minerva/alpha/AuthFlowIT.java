package com.minerva.alpha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import com.jayway.jsonpath.JsonPath;

class AuthFlowIT extends IntegrationTest {

    private static final String RAW_NONCE = "nonce-" + UUID.randomUUID();

    private static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    private String appleSignIn(String idToken, String nonce, String fullName) throws Exception {
        return postJson("/api/v1/auth/apple", """
                {"idToken":"%s","nonce":"%s","fullName":"%s"}""".formatted(idToken, nonce, fullName))
                .andReturn().getResponse().getContentAsString();
    }

    private String appleToken(String subject, String email) throws NoSuchAlgorithmException {
        return idp.appleToken(APPLE_CLIENT)
                .subject(subject)
                .email(email, "true")
                .nonceClaim(sha256Hex(RAW_NONCE))
                .build();
    }

    @Test
    void firstGoogleSignInCreatesAccountOnFreePlan() throws Exception {
        String email = uniqueEmail();
        String tokens = signInWithGoogle(idp.googleToken(GOOGLE_CLIENT)
                .email(email.toUpperCase(), true).name("Jane Investor").build());

        assertThat(field(tokens, "tokenType")).isEqualTo("Bearer");
        getWithToken("/api/v1/me", field(tokens, "accessToken"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.displayName").value("Jane Investor"))
                .andExpect(jsonPath("$.providers").value(containsInAnyOrder("GOOGLE")))
                .andExpect(jsonPath("$.plan.plan").value("FREE"))
                .andExpect(jsonPath("$.plan.maxWatchlistSymbols").value(5))
                .andExpect(jsonPath("$.plan.features").value(
                        containsInAnyOrder("BASIC_PRICE_ALERTS", "LIMITED_AI_ANALYSIS")));
    }

    @Test
    void repeatSignInReturnsSameAccount() throws Exception {
        String subject = "google-" + UUID.randomUUID();
        String first = signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).subject(subject).build());
        String second = signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).subject(subject).build());

        assertThat(userId(second)).isEqualTo(userId(first));
    }

    @Test
    void appleSignInWithSameVerifiedEmailLinksToExistingAccount() throws Exception {
        String email = uniqueEmail();
        String google = signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).email(email, true).build());

        String apple = appleSignIn(appleToken("apple-" + UUID.randomUUID(), email), RAW_NONCE, "Ignored Name");

        assertThat(userId(apple)).isEqualTo(userId(google));
        getWithToken("/api/v1/me", field(apple, "accessToken"))
                .andExpect(jsonPath("$.providers").value(containsInAnyOrder("APPLE", "GOOGLE")));
    }

    @Test
    void unverifiedEmailNeverLinksAccounts() throws Exception {
        String email = uniqueEmail();
        String verified = signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).email(email, true).build());
        String unverified = signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).email(email, false).build());

        assertThat(userId(unverified)).isNotEqualTo(userId(verified));
        getWithToken("/api/v1/me", field(unverified, "accessToken"))
                .andExpect(jsonPath("$.email").doesNotExist());
    }

    @Test
    void appleFirstSignInUsesClientSuppliedName() throws Exception {
        String tokens = appleSignIn(appleToken("apple-" + UUID.randomUUID(), uniqueEmail()), RAW_NONCE, "Ada Apple");

        getWithToken("/api/v1/me", field(tokens, "accessToken"))
                .andExpect(jsonPath("$.displayName").value("Ada Apple"))
                .andExpect(jsonPath("$.providers").value(containsInAnyOrder("APPLE")));
    }

    @Test
    void appleSignInWithWrongNonceIsRejected() throws Exception {
        postJson("/api/v1/auth/apple", """
                {"idToken":"%s","nonce":"wrong-nonce"}""".formatted(appleToken("apple-x", uniqueEmail())))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void googleTokenForAnotherAppIsRejected() throws Exception {
        postJson("/api/v1/auth/google", "{\"idToken\":\"%s\"}".formatted(idp.googleToken("other-app").build()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("Authentication failed"));
    }

    @Test
    void forgedGoogleTokenIsRejected() throws Exception {
        String forged = idp.googleToken(GOOGLE_CLIENT).signedWithUnpublishedKey().build();

        postJson("/api/v1/auth/google", "{\"idToken\":\"%s\"}".formatted(forged))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void blankIdTokenIsBadRequest() throws Exception {
        postJson("/api/v1/auth/google", "{\"idToken\":\"\"}").andExpect(status().isBadRequest());
        postJson("/api/v1/auth/apple", "{\"idToken\":\"x\"}").andExpect(status().isBadRequest());
    }

    @Test
    void refreshRotatesTokens() throws Exception {
        String tokens = signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).build());

        String refreshed = refresh(field(tokens, "refreshToken"));

        assertThat(field(refreshed, "refreshToken")).isNotEqualTo(field(tokens, "refreshToken"));
        assertThat(userId(refreshed)).isEqualTo(userId(tokens));
        getWithToken("/api/v1/me", field(refreshed, "accessToken")).andExpect(status().isOk());
    }

    @Test
    void reusingARotatedRefreshTokenRevokesTheWholeFamily() throws Exception {
        String tokens = signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).build());
        String original = field(tokens, "refreshToken");
        String rotated = field(refresh(original), "refreshToken");

        refreshExpectingStatus(original, 401); // replay of a used token
        refreshExpectingStatus(rotated, 401);  // ...revoked the legitimate successor too
    }

    @Test
    void logoutRevokesRefreshToken() throws Exception {
        String refreshToken = field(signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).build()), "refreshToken");

        postJson("/api/v1/auth/logout", "{\"refreshToken\":\"%s\"}".formatted(refreshToken))
                .andExpect(status().isNoContent());

        refreshExpectingStatus(refreshToken, 401);
        // Logout is idempotent, including for unknown tokens.
        postJson("/api/v1/auth/logout", "{\"refreshToken\":\"unknown\"}").andExpect(status().isNoContent());
    }

    @Test
    void unknownRefreshTokenIsRejected() throws Exception {
        refreshExpectingStatus("not-a-real-token", 401);
    }

    @Test
    void deletingAccountRevokesTokensAndFreesTheSignIn() throws Exception {
        String subject = "google-" + UUID.randomUUID();
        String email = uniqueEmail();
        String tokens = signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).subject(subject).email(email, true).build());
        String accessToken = field(tokens, "accessToken");

        mvc.perform(delete("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isNoContent());

        refreshExpectingStatus(field(tokens, "refreshToken"), 401);
        getWithToken("/api/v1/me", accessToken).andExpect(status().isNotFound());

        // Signing in again with the same Google account starts a brand-new account.
        String again = signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).subject(subject).email(email, true).build());
        assertThat(userId(again)).isNotEqualTo(userId(tokens));
        getWithToken("/api/v1/me", field(again, "accessToken"))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.plan.plan").value("FREE"));
    }

    @Test
    void accessTokenFromAnotherIssuerIsRejected() throws Exception {
        String foreign = idp.googleToken(GOOGLE_CLIENT).build(); // valid JWT, but not signed by Minerva Alpha
        getWithToken("/api/v1/me", foreign).andExpect(status().isUnauthorized());
    }

    private String refresh(String refreshToken) throws Exception {
        return postJson("/api/v1/auth/refresh", "{\"refreshToken\":\"%s\"}".formatted(refreshToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private void refreshExpectingStatus(String refreshToken, int expected) throws Exception {
        postJson("/api/v1/auth/refresh", "{\"refreshToken\":\"%s\"}".formatted(refreshToken))
                .andExpect(status().is(expected));
    }

    /** The user id is the {@code sub} of our access token. */
    private static String userId(String tokenResponse) {
        String payload = field(tokenResponse, "accessToken").split("\\.")[1];
        String json = new String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8);
        return JsonPath.read(json, "$.sub");
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest);
    }
}
