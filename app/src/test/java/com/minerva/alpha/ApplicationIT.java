package com.minerva.alpha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class ApplicationIT extends IntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void liquibaseAppliedEveryChangeset() {
        // Liquibase creates its tracking table in upper case; MySQL table names are case-sensitive on Linux.
        List<String> ids = jdbc.queryForList("select ID from DATABASECHANGELOG order by ORDEREXECUTED", String.class);

        assertThat(ids).containsExactly(
                "001-create-users",
                "001-create-user-roles",
                "002-create-user-identities",
                "003-create-refresh-tokens",
                "004-create-subscription-plans",
                "004-create-subscription-plan-features",
                "004-create-user-subscriptions",
                "005-seed-subscription-plans",
                "006-create-symbols",
                "007-create-daily-bars",
                "008-create-company-profiles",
                "008-create-key-metrics",
                "009-create-news-articles",
                "010-create-watchlist-items",
                "011-create-shedlock",
                "012-create-signal-scores",
                "013-create-backtest-runs",
                "014-create-alerts",
                "014-create-alert-events",
                "014-create-push-devices",
                "015-plan-max-active-alerts",
                "016-user-subscriptions-status-period-end",
                "017-create-stock-analyses",
                "017-create-ai-analysis-batches",
                "017-create-ai-analysis-views");
    }

    @Test
    void atMostOneActiveSubscriptionPerUser() {
        byte[] userId = insertUser();
        insertSubscription(userId, "ACTIVE");
        insertSubscription(userId, "CANCELED");
        insertSubscription(userId, "CANCELED");

        assertThatThrownBy(() -> insertSubscription(userId, "ACTIVE"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void providerSubjectsAreCaseSensitive() {
        byte[] userId = insertUser();
        insertIdentity(userId, "APPLE", "001234.abcDEF");
        insertIdentity(userId, "APPLE", "001234.ABCdef");

        assertThatThrownBy(() -> insertIdentity(userId, "APPLE", "001234.abcDEF"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private byte[] insertUser() {
        byte[] id = uuidBytes(UUID.randomUUID());
        jdbc.update("insert into users (id, status, created_at, updated_at) values (?, 'ACTIVE', now(6), now(6))", id);
        return id;
    }

    private void insertSubscription(byte[] userId, String status) {
        jdbc.update("""
                insert into user_subscriptions (id, user_id, plan_code, status, started_at, created_at, updated_at)
                values (?, ?, 'FREE', ?, now(6), now(6), now(6))""",
                uuidBytes(UUID.randomUUID()), userId, status);
    }

    private void insertIdentity(byte[] userId, String provider, String subject) {
        jdbc.update("""
                insert into user_identities (id, user_id, provider, provider_subject, created_at, last_login_at)
                values (?, ?, ?, ?, now(6), now(6))""",
                uuidBytes(UUID.randomUUID()), userId, provider, subject);
    }

    private static byte[] uuidBytes(UUID uuid) {
        return ByteBuffer.allocate(16)
                .putLong(uuid.getMostSignificantBits())
                .putLong(uuid.getLeastSignificantBits())
                .array();
    }

    @Test
    void plansAreSeeded() {
        List<Map<String, Object>> plans = jdbc.queryForList(
                "select code, monthly_price_cents, max_watchlist_symbols from subscription_plans order by monthly_price_cents");

        assertThat(plans).extracting(p -> p.get("code")).containsExactly("FREE", "PRO", "PREMIUM");
        assertThat(plans).extracting(p -> p.get("monthly_price_cents")).containsExactly(0, 999, 1999);
        assertThat(plans.getFirst().get("max_watchlist_symbols")).isEqualTo(5);
    }

    @Test
    void healthIsUpIncludingDatabaseAndRedis() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void openApiDocsArePublic() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/auth/google']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/me']").exists());
    }

    @Test
    void protectedEndpointsRequireAToken() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }
}
