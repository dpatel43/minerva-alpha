package com.minerva.alpha;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.minerva.alpha.auth.testing.FakeIdentityProvider;
import com.minerva.alpha.marketdata.testing.FakeMarketDataServer;

/**
 * Base class for full-stack tests: real MySQL, Redis and Kafka (Testcontainers), fake Google/Apple identity
 * provider, fake Massive/Finnhub/Expo/RevenueCat/Anthropic APIs, and MockMvc against the real security chain.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
public abstract class IntegrationTest {

    protected static final String GOOGLE_CLIENT = "test-google-client.apps.googleusercontent.com";
    protected static final String APPLE_CLIENT = "dev.minervaims.minervaalpha";

    /** Shared by every test class and cached Spring context for the whole JVM, so it is never stopped. */
    protected static final FakeIdentityProvider idp = FakeIdentityProvider.start();

    /** Stands in for Massive and Finnhub; shared like {@link #idp}. */
    protected static final FakeMarketDataServer market = FakeMarketDataServer.start();

    /** Stands in for Expo's push service; shared like {@link #idp}. */
    protected static final FakeExpoPushServer expo = FakeExpoPushServer.start();

    /** Stands in for RevenueCat's REST API; shared like {@link #idp}. */
    protected static final FakeRevenueCatServer revenueCat = FakeRevenueCatServer.start();

    /** Stands in for Anthropic's API (messages and batches); shared like {@link #idp}. */
    protected static final FakeAnthropicServer anthropic = FakeAnthropicServer.start();

    @Autowired
    protected MockMvc mvc;

    @DynamicPropertySource
    static void identityProviders(DynamicPropertyRegistry registry) {
        registry.add("minerva-alpha.auth.google.jwk-set-uri", idp::jwkSetUri);
        registry.add("minerva-alpha.auth.google.client-ids", () -> GOOGLE_CLIENT);
        registry.add("minerva-alpha.auth.apple.jwk-set-uri", idp::jwkSetUri);
        registry.add("minerva-alpha.auth.apple.client-ids", () -> APPLE_CLIENT);
        registry.add("minerva-alpha.marketdata.massive.base-url", market::baseUrl);
        registry.add("minerva-alpha.marketdata.massive.api-key", () -> "test-massive-key");
        registry.add("minerva-alpha.marketdata.finnhub.base-url", market::baseUrl);
        registry.add("minerva-alpha.marketdata.finnhub.api-key", () -> "test-finnhub-key");
        registry.add("minerva-alpha.alerts.push.base-url", expo::baseUrl);
        registry.add("minerva-alpha.billing.revenuecat.base-url", revenueCat::baseUrl);
        registry.add("minerva-alpha.ai.base-url", anthropic::baseUrl);
    }

    protected ResultActions postJson(String path, String json) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    protected ResultActions getWithToken(String path, String accessToken) throws Exception {
        return mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));
    }

    /** Signs in with Google and returns the token response body. */
    protected String signInWithGoogle(String idToken) throws Exception {
        return postJson("/api/v1/auth/google", "{\"idToken\":\"%s\"}".formatted(idToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    protected static String field(String json, String path) {
        return JsonPath.read(json, "$." + path);
    }
}
