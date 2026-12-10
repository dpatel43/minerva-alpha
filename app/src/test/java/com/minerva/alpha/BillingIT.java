package com.minerva.alpha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import com.minerva.alpha.subscription.billing.RevenueCatSync;

/** RevenueCat webhook → customer info from the fake RevenueCat API → the user's plan. */
class BillingIT extends IntegrationTest {

    private static final String WEBHOOK = "/api/v1/billing/revenuecat/webhook";
    private static final String SECRET = "test-webhook-secret";

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    RevenueCatSync sync;

    private String token;
    private String userId;

    @BeforeEach
    void setUp() throws Exception {
        revenueCat.reset();
        token = field(signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).build()), "accessToken");
        userId = field(getWithToken("/api/v1/me", token).andReturn().getResponse().getContentAsString(), "id");
    }

    private ResultActions webhook(String authorization, String type, String appUserId) throws Exception {
        var request = post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content("""
                {"api_version": "1.0", "event": {"id": "evt-%s", "type": "%s", "environment": "PRODUCTION",
                  "app_user_id": "%s", "original_app_user_id": "$RCAnonymousID:87c6049c58069238dce29853916d624c",
                  "aliases": ["$RCAnonymousID:8069238d6049ce87cc529853916d624c"], "entitlement_ids": ["premium"],
                  "product_id": "premium_monthly", "event_timestamp_ms": 1796817600000, "store": "APP_STORE"}}
                """.formatted(type, type, appUserId));
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return mvc.perform(request);
    }

    private String plan() throws Exception {
        return field(getWithToken("/api/v1/me", token).andReturn().getResponse().getContentAsString(), "plan.plan");
    }

    private Map<String, Object> activeRow() {
        return jdbc.queryForMap("""
                SELECT plan_code, current_period_end, external_ref FROM user_subscriptions
                WHERE user_id = UUID_TO_BIN(?) AND status = 'ACTIVE'
                """, userId);
    }

    private Instant periodEnd() {
        return ((LocalDateTime) activeRow().get("current_period_end")).toInstant(ZoneOffset.UTC);
    }

    @Test
    void aPurchaseUpgradesTheUserUntilThePeriodEnd() throws Exception {
        Instant end = Instant.now().plus(Duration.ofDays(30)).truncatedTo(ChronoUnit.SECONDS);
        revenueCat.entitlement(userId, "premium", "premium_monthly", end, false);

        webhook(SECRET, "INITIAL_PURCHASE", userId).andExpect(status().isOk());

        assertThat(plan()).isEqualTo("PREMIUM");
        getWithToken("/api/v1/me", token).andExpect(jsonPath("$.plan.maxWatchlistSymbols").isEmpty());
        Map<String, Object> row = activeRow();
        assertThat(row.get("external_ref")).isEqualTo("revenuecat");
        assertThat(periodEnd()).isEqualTo(end);
        // Our secret API key, and only our user's id (the anonymous ids are skipped)
        assertThat(revenueCat.requests()).containsExactly(
                new FakeRevenueCatServer.Request("/v1/subscribers/" + userId, "Bearer test-revenuecat-key"));
    }

    @Test
    void anExpiryReturnsTheUserToFreeAndKeepsHistory() throws Exception {
        revenueCat.entitlement(userId, "pro", "pro_monthly", Instant.now().plus(Duration.ofDays(30)), false);
        webhook(SECRET, "INITIAL_PURCHASE", userId).andExpect(status().isOk());
        assertThat(plan()).isEqualTo("PRO");

        revenueCat.entitlement(userId, "pro", "pro_monthly", Instant.now().minus(Duration.ofMinutes(5)), false);
        webhook(SECRET, "EXPIRATION", userId).andExpect(status().isOk());

        assertThat(plan()).isEqualTo("FREE");
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(plan_code, ':', status) FROM user_subscriptions WHERE user_id = UUID_TO_BIN(?)
                ORDER BY created_at, status
                """, String.class, userId))
                .containsExactlyInAnyOrder("FREE:REPLACED", "PRO:EXPIRED", "FREE:ACTIVE");
    }

    @Test
    void aRenewalExtendsThePeriodAndDuplicatesDoNoHarm() throws Exception {
        revenueCat.entitlement(userId, "pro", "pro_monthly", Instant.now().plus(Duration.ofDays(2)), false);
        webhook(SECRET, "INITIAL_PURCHASE", userId).andExpect(status().isOk());
        Instant renewed = Instant.now().plus(Duration.ofDays(32)).truncatedTo(ChronoUnit.SECONDS);
        revenueCat.entitlement(userId, "pro", "pro_monthly", renewed, false);

        webhook(SECRET, "RENEWAL", userId).andExpect(status().isOk());
        webhook(SECRET, "RENEWAL", userId).andExpect(status().isOk());

        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM user_subscriptions WHERE user_id = UUID_TO_BIN(?)", Integer.class, userId))
                .isEqualTo(2); // the first Free row and one Pro row, extended in place
        assertThat(periodEnd()).isEqualTo(renewed);
    }

    @Test
    void sandboxPurchasesDontCountInProduction() throws Exception {
        revenueCat.entitlement(userId, "premium", "premium_monthly", Instant.now().plus(Duration.ofDays(30)), true);

        webhook(SECRET, "INITIAL_PURCHASE", userId).andExpect(status().isOk());

        assertThat(plan()).isEqualTo("FREE");
    }

    @Test
    void aWrongOrMissingSecretIsRefused() throws Exception {
        revenueCat.entitlement(userId, "premium", "premium_monthly", Instant.now().plus(Duration.ofDays(30)), false);

        webhook(null, "INITIAL_PURCHASE", userId).andExpect(status().isUnauthorized());
        webhook("wrong", "INITIAL_PURCHASE", userId).andExpect(status().isUnauthorized());
        // Looks like a user token, but is never read as one on this path
        webhook("Bearer " + token, "INITIAL_PURCHASE", userId).andExpect(status().isUnauthorized());

        assertThat(revenueCat.requests()).isEmpty();
        assertThat(plan()).isEqualTo("FREE");
    }

    @Test
    void testEventsAndUnknownUsersAreAcknowledgedWithoutCallingRevenueCat() throws Exception {
        webhook(SECRET, "TEST", userId).andExpect(status().isOk());
        webhook(SECRET, "INITIAL_PURCHASE", "00000000-0000-0000-0000-000000000000").andExpect(status().isOk());
        webhook(SECRET, "INITIAL_PURCHASE", "$RCAnonymousID:abc").andExpect(status().isOk());

        assertThat(revenueCat.requests()).isEmpty();
    }

    @Test
    void revenueCatDownMakesTheWebhookFailSoItIsRetried() throws Exception {
        revenueCat.failWith(500);

        webhook(SECRET, "INITIAL_PURCHASE", userId).andExpect(status().isServiceUnavailable());

        assertThat(plan()).isEqualTo("FREE");
    }

    @Test
    void aPlanGivenByHandIsNeverChangedByBilling() throws Exception {
        jdbc.update("""
                UPDATE user_subscriptions SET plan_code = 'PREMIUM', external_ref = 'manual-grant'
                WHERE user_id = UUID_TO_BIN(?) AND status = 'ACTIVE'
                """, userId);

        webhook(SECRET, "EXPIRATION", userId).andExpect(status().isOk());

        assertThat(plan()).isEqualTo("PREMIUM");
    }

    @Test
    void aLapsedPeriodCountsAsFreeAndTheReconcilerSettlesIt() throws Exception {
        revenueCat.entitlement(userId, "pro", "pro_monthly", Instant.now().plus(Duration.ofDays(30)), false);
        webhook(SECRET, "INITIAL_PURCHASE", userId).andExpect(status().isOk());
        // The period ended two hours ago (past the 1h tolerance) and no webhook came
        jdbc.update("""
                UPDATE user_subscriptions SET current_period_end = UTC_TIMESTAMP(6) - INTERVAL 2 HOUR
                WHERE user_id = UUID_TO_BIN(?) AND status = 'ACTIVE'
                """, userId);
        assertThat(plan()).isEqualTo("FREE");

        // RevenueCat has the renewal: the reconciler finds the lapsed row and extends it
        Instant renewed = Instant.now().plus(Duration.ofDays(29)).truncatedTo(ChronoUnit.SECONDS);
        revenueCat.entitlement(userId, "pro", "pro_monthly", renewed, false);
        assertThat(sync.reconcileLapsed()).isPositive();

        assertThat(plan()).isEqualTo("PRO");
        assertThat(revenueCat.requests()).extracting(FakeRevenueCatServer.Request::path)
                .contains("/v1/subscribers/" + userId);
        assertThat(periodEnd()).isEqualTo(renewed);
    }

    @Test
    void theWebhookIsNotInTheApiDocs() throws Exception {
        String docs = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(docs).doesNotContain(WEBHOOK);
    }
}
