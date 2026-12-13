package com.minerva.alpha;

import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.finnhubQuote;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import io.micrometer.core.instrument.MeterRegistry;

import com.minerva.alpha.alerts.AlertEvaluator;
import com.minerva.alpha.alerts.PushSender;
import com.minerva.alpha.common.event.market.DailyBarsIngested;
import com.minerva.alpha.common.event.market.SignalScoreChanged;
import com.minerva.alpha.infrastructure.redis.RedisKeys;

class AlertsIT extends IntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final List<String> TICKERS =
            List.of("AL1", "AL2", "AL3", "AL4", "AL5", "AL6", "AL7", "AL8", "AL9", "ALA", "ALB", "ALC");

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    AlertEvaluator evaluator;

    @Autowired
    PushSender push;

    @Autowired
    ApplicationEventPublisher publisher;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    MeterRegistry meters;

    private String token;
    private String userId;

    @BeforeEach
    void setUp() throws Exception {
        market.reset();
        expo.reset();
        jdbc.update("DELETE FROM alerts");
        jdbc.update("DELETE FROM alert_events");
        jdbc.update("DELETE FROM push_devices");
        for (String ticker : TICKERS) {
            jdbc.update("""
                    INSERT INTO symbols (ticker, name, exchange, type, currency, active, tracked, created_at, updated_at)
                    VALUES (?, ?, 'XNAS', 'CS', 'USD', TRUE, TRUE, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)) AS n
                    ON DUPLICATE KEY UPDATE active = TRUE, tracked = TRUE
                    """, ticker, ticker + " Corp");
            jdbc.update("DELETE FROM daily_bars WHERE ticker = ?", ticker);
            jdbc.update("DELETE FROM signal_scores WHERE ticker = ?", ticker);
            redis.delete(RedisKeys.key("quote", ticker));
        }
        token = field(signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).build()), "accessToken");
        userId = field(getWithToken("/api/v1/me", token).andReturn().getResponse().getContentAsString(), "id");
    }

    // ---- Rules

    @Test
    void createListUpdateAndDelete() throws Exception {
        String id = field(create("al1", "PRICE_ABOVE", "200.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ticker").value("AL1"))
                .andExpect(jsonPath("$.name").value("AL1 Corp"))
                .andExpect(jsonPath("$.threshold").value(200))
                .andExpect(jsonPath("$.active").value(true))
                .andReturn().getResponse().getContentAsString(), "id");

        getWithToken("/api/v1/alerts", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].kind").value("PRICE_ABOVE"));

        patchAlert(id, "{\"active\":false,\"threshold\":210.5}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.threshold").value(210.5));

        mvc.perform(delete("/api/v1/alerts/" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNoContent());
        getWithToken("/api/v1/alerts", token).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void invalidAlertsAreRejected() throws Exception {
        create("AL1", "PRICE_ABOVE", null).andExpect(status().isBadRequest());
        create("AL1", "PRICE_BELOW", "0").andExpect(status().isBadRequest());
        create("ZZZZ", "PRICE_ABOVE", "10").andExpect(status().isNotFound());
        create("AL1", "SOMETHING", "10").andExpect(status().isBadRequest());
        setPlan("PRO");
        create("AL1", "SCORE_ABOVE", "150").andExpect(status().isBadRequest());
        create("AL1", "LABEL_CHANGE", "10").andExpect(status().isBadRequest());
    }

    @Test
    void anotherUsersAlertIsNotFound() throws Exception {
        String id = field(create("AL1", "PRICE_ABOVE", "10").andReturn().getResponse().getContentAsString(), "id");
        String other = field(signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).build()), "accessToken");

        mvc.perform(delete("/api/v1/alerts/" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + other))
                .andExpect(status().isNotFound());
    }

    @Test
    void freePlanAllowsFiveActivePriceAlertsAndNoScoreAlerts() throws Exception {
        String first = null;
        for (String ticker : TICKERS.subList(0, 5)) {
            String body = create(ticker, "PRICE_ABOVE", "100").andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            first = first == null ? field(body, "id") : first;
        }
        create("AL6", "PRICE_ABOVE", "100")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Plan limit reached"));

        patchAlert(first, "{\"active\":false}").andExpect(status().isOk());
        create("AL6", "PRICE_BELOW", "50").andExpect(status().isCreated());
        patchAlert(first, "{\"active\":true}").andExpect(status().isConflict());

        create("AL7", "LABEL_CHANGE", null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Upgrade required"));
        create("AL7", "SCORE_ABOVE", "70").andExpect(status().isForbidden());
    }

    @Test
    void creatingAnAlertTracksTheSymbol() throws Exception {
        jdbc.update("UPDATE symbols SET tracked = FALSE WHERE ticker = 'AL8'");

        create("AL8", "PRICE_ABOVE", "10").andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("SELECT tracked FROM symbols WHERE ticker = 'AL8'", Boolean.class)).isTrue();
    }

    // ---- Price checks

    @Test
    void liveQuoteFiresOnceAndSwitchesTheAlertOff() throws Exception {
        create("AL2", "PRICE_ABOVE", "100").andExpect(status().isCreated());
        create("AL2", "PRICE_BELOW", "50").andExpect(status().isCreated());
        market.stub("/quote", finnhubQuote(101.25));

        assertThat(evaluator.checkLivePrices()).isEqualTo(1);
        assertThat(evaluator.checkLivePrices()).isZero();

        getWithToken("/api/v1/alerts/events", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(1))
                .andExpect(jsonPath("$.events.length()").value(1))
                .andExpect(jsonPath("$.events[0].ticker").value("AL2"))
                .andExpect(jsonPath("$.events[0].kind").value("PRICE_ABOVE"))
                .andExpect(jsonPath("$.events[0].title").value("AL2 rose to $101.25"))
                .andExpect(jsonPath("$.events[0].read").value(false));
        getWithToken("/api/v1/alerts", token)
                .andExpect(jsonPath("$[?(@.kind == 'PRICE_ABOVE')].active").value(false))
                .andExpect(jsonPath("$[?(@.kind == 'PRICE_ABOVE')].lastTriggeredAt").isNotEmpty())
                .andExpect(jsonPath("$[?(@.kind == 'PRICE_BELOW')].active").value(true));
    }

    @Test
    void reArmingAFiredAlertLetsItFireAgain() throws Exception {
        String id = field(create("AL3", "PRICE_BELOW", "50").andReturn().getResponse().getContentAsString(), "id");
        market.stub("/quote", finnhubQuote(49));
        assertThat(evaluator.checkLivePrices()).isEqualTo(1);

        patchAlert(id, "{\"active\":true}").andExpect(jsonPath("$.active").value(true));
        assertThat(evaluator.checkLivePrices()).isEqualTo(1);
    }

    @Test
    void dailyBarUsesTheDayRangeAndIgnoresBarsFromBeforeTheAlert() throws Exception {
        LocalDate today = LocalDate.now(NEW_YORK);
        insertBar("AL4", today, 90, 120, 100);
        insertBar("AL5", today.minusDays(3), 40, 60, 50);
        create("AL4", "PRICE_ABOVE", "115").andExpect(status().isCreated());
        create("AL4", "PRICE_BELOW", "85").andExpect(status().isCreated());
        create("AL5", "PRICE_BELOW", "45").andExpect(status().isCreated());

        assertThat(evaluator.checkDailyBars(List.of("AL4", "AL5", "AL6"))).isEqualTo(1);

        getWithToken("/api/v1/alerts/events", token)
                .andExpect(jsonPath("$.events.length()").value(1))
                .andExpect(jsonPath("$.events[0].title").value("AL4 reached $115.00"));
    }

    @Test
    void dailyBarsEventIsCheckedThroughKafka() throws Exception {
        LocalDate today = LocalDate.now(NEW_YORK);
        insertBar("AL9", today, 10, 12, 11);
        create("AL9", "PRICE_BELOW", "10.5").andExpect(status().isCreated());

        publisher.publishEvent(new DailyBarsIngested(today, today, List.of("AL9")));

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(eventCount()).isEqualTo(1));
    }

    // ---- Score checks

    @Test
    void scoreAndLabelAlertsFireForProUsers() throws Exception {
        setPlan("PRO");
        create("ALA", "LABEL_CHANGE", null).andExpect(status().isCreated());
        create("ALA", "SCORE_ABOVE", "70").andExpect(status().isCreated());
        LocalDate today = LocalDate.now(NEW_YORK);
        SignalScoreChanged up = new SignalScoreChanged("ALA", today, new BigDecimal("72.40"),
                new BigDecimal("55.00"), "BULLISH", "NEUTRAL");

        assertThat(evaluator.onScoreChanged(up)).isEqualTo(2);
        assertThat(evaluator.onScoreChanged(up)).as("redelivered event").isZero();
        assertThat(evaluator.onScoreChanged(new SignalScoreChanged("ALA", today.plusDays(1),
                new BigDecimal("80"), new BigDecimal("72.40"), "STRONG_BULLISH_SETUP", "BULLISH")))
                .as("label alerts repeat; the score alert already fired").isEqualTo(1);

        getWithToken("/api/v1/alerts/events", token)
                .andExpect(jsonPath("$.events.length()").value(3))
                .andExpect(jsonPath("$.events[?(@.title == 'ALA is now bullish')]").exists())
                .andExpect(jsonPath("$.events[?(@.title == 'ALA score rose to 72.4')]").exists())
                .andExpect(jsonPath("$.events[?(@.title == 'ALA is now strong bullish setup')]").exists());
    }

    @Test
    void scoreAlertsOfDowngradedUsersDontFire() throws Exception {
        setPlan("PRO");
        create("ALB", "LABEL_CHANGE", null).andExpect(status().isCreated());
        setPlan("FREE");

        assertThat(evaluator.onScoreChanged(new SignalScoreChanged("ALB", LocalDate.now(NEW_YORK),
                new BigDecimal("30"), new BigDecimal("50"), "BEARISH", "NEUTRAL"))).isZero();
    }

    @Test
    void eveningCheckCatchesScoresThatDriftedPastTheThreshold() throws Exception {
        setPlan("PRO");
        create("ALC", "SCORE_BELOW", "40").andExpect(status().isCreated());
        jdbc.update("""
                INSERT INTO signal_scores (ticker, as_of_date, model_version, total, label, factors, coverage, computed_at)
                VALUES ('ALC', ?, 'v1', 38.5, 'BEARISH', '[]', '{}', UTC_TIMESTAMP(6))
                """, LocalDate.now(NEW_YORK));

        assertThat(evaluator.checkScores()).isEqualTo(1);
        assertThat(evaluator.checkScores()).isZero();
    }

    // ---- Inbox

    @Test
    void eventsCanBeMarkedReadAndPaged() throws Exception {
        create("AL1", "PRICE_ABOVE", "10").andExpect(status().isCreated());
        create("AL2", "PRICE_ABOVE", "10").andExpect(status().isCreated());
        create("AL3", "PRICE_ABOVE", "10").andExpect(status().isCreated());
        market.stub("/quote", finnhubQuote(11));
        assertThat(evaluator.checkLivePrices()).isEqualTo(3);

        String page = getWithToken("/api/v1/alerts/events?limit=2", token)
                .andExpect(jsonPath("$.events.length()").value(2))
                .andExpect(jsonPath("$.unreadCount").value(3))
                .andReturn().getResponse().getContentAsString();
        String newest = field(page, "events[0].id");
        String lastOnPage = field(page, "events[1].triggeredAt");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/alerts/events")
                        .param("before", lastOnPage).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(jsonPath("$.events.length()").value(1));

        mvc.perform(post("/api/v1/alerts/events/" + newest + "/read")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNoContent());
        getWithToken("/api/v1/alerts/events", token)
                .andExpect(jsonPath("$.unreadCount").value(2))
                .andExpect(jsonPath("$.events[0].read").value(true));

        mvc.perform(post("/api/v1/alerts/events/read-all").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNoContent());
        getWithToken("/api/v1/alerts/events", token).andExpect(jsonPath("$.unreadCount").value(0));
    }

    // ---- Push

    @Test
    void firedAlertsArePushedToRegisteredPhones() throws Exception {
        registerDevice("ExponentPushToken[phone-1]", "IOS").andExpect(status().isNoContent());
        registerDevice("ExponentPushToken[phone-2]", "ANDROID").andExpect(status().isNoContent());
        expo.answer(t -> t.equals("ExponentPushToken[phone-2]")
                ? FakeExpoPushServer.deviceNotRegistered() : FakeExpoPushServer.ok());
        create("AL1", "PRICE_ABOVE", "10").andExpect(status().isCreated());
        market.stub("/quote", finnhubQuote(12));
        evaluator.checkLivePrices();

        assertThat(push.sendPending()).isEqualTo(1);
        assertThat(push.sendPending()).as("nothing left").isZero();

        assertThat(expo.requestBodies()).hasSize(1);
        assertThat(expo.requestBodies().getFirst())
                .contains("ExponentPushToken[phone-1]", "ExponentPushToken[phone-2]", "AL1 rose to $12.00",
                        "\"ticker\":\"AL1\"");
        assertThat(jdbc.queryForObject("SELECT push_status FROM alert_events", String.class)).isEqualTo("SENT");
        assertThat(jdbc.queryForList("SELECT token FROM push_devices", String.class))
                .containsExactly("ExponentPushToken[phone-1]");
    }

    @Test
    void pushIsRetriedWhenExpoFailsAndSkippedWithoutPhones() throws Exception {
        create("AL1", "PRICE_ABOVE", "10").andExpect(status().isCreated());
        market.stub("/quote", finnhubQuote(13));
        evaluator.checkLivePrices();

        assertThat(push.sendPending()).isZero();
        assertThat(jdbc.queryForObject("SELECT push_status FROM alert_events", String.class))
                .isEqualTo("NO_DEVICES");

        jdbc.update("UPDATE alert_events SET push_status = 'PENDING'");
        registerDevice("ExpoPushToken[phone-3]", "IOS").andExpect(status().isNoContent());
        expo.failWith(500);
        assertThat(push.sendPending()).isZero();
        assertThat(jdbc.queryForMap("SELECT push_status, push_attempts FROM alert_events"))
                .containsEntry("push_status", "PENDING").containsEntry("push_attempts", 1);

        expo.reset();
        assertThat(push.sendPending()).isEqualTo(1);
    }

    @Test
    void alertJobsAreCountedForPrometheus() throws Exception {
        double firedLive = counter("alerts.fired", "source", "live");
        double sent = counter("alerts.push.events", "status", "sent");
        registerDevice("ExponentPushToken[phone-4]", "IOS").andExpect(status().isNoContent());
        create("AL3", "PRICE_ABOVE", "10").andExpect(status().isCreated());
        market.stub("/quote", finnhubQuote(11));

        evaluator.checkLivePrices();

        assertThat(counter("alerts.fired", "source", "live")).isEqualTo(firedLive + 1);
        assertThat(meters.get("alerts.live.symbols").gauge().value()).isEqualTo(1);
        assertThat(meters.get("alerts.live.symbols.limit").gauge().value()).isEqualTo(200);
        // Stored in UTC
        jdbc.update("UPDATE alert_events SET triggered_at = UTC_TIMESTAMP(6) - INTERVAL 300 SECOND");
        assertThat(meters.get("alerts.push.oldest.pending").gauge().value()).isBetween(295.0, 400.0);

        assertThat(push.sendPending()).isEqualTo(1);

        assertThat(counter("alerts.push.events", "status", "sent")).isEqualTo(sent + 1);
        assertThat(meters.get("alerts.push.oldest.pending").gauge().value()).isZero();
    }

    private double counter(String name, String tag, String value) {
        return meters.get(name).tag(tag, value).counter().count();
    }

    @Test
    void deviceTokensAreValidatedAndCanBeRemoved() throws Exception {
        registerDevice("not-a-token", "IOS").andExpect(status().isBadRequest());
        registerDevice("ExponentPushToken[x]", "WINDOWS").andExpect(status().isBadRequest());
        registerDevice("ExponentPushToken[x]", "IOS").andExpect(status().isNoContent());
        registerDevice("ExponentPushToken[x]", "IOS").andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM push_devices", Integer.class)).isEqualTo(1);

        mvc.perform(delete("/api/v1/devices").param("token", "ExponentPushToken[x]")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM push_devices", Integer.class)).isZero();
    }

    @Test
    void deletingTheAccountRemovesAlertsEventsAndPhones() throws Exception {
        create("AL1", "PRICE_ABOVE", "10").andExpect(status().isCreated());
        market.stub("/quote", finnhubQuote(14));
        evaluator.checkLivePrices();
        registerDevice("ExponentPushToken[gone]", "IOS").andExpect(status().isNoContent());

        mvc.perform(delete("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNoContent());

        for (String table : List.of("alerts", "alert_events", "push_devices")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE user_id = UUID_TO_BIN(?)",
                    Integer.class, userId)).as(table).isZero();
        }
    }

    // ---- Helpers

    private ResultActions create(String ticker, String kind, String threshold) throws Exception {
        String json = threshold == null
                ? "{\"ticker\":\"%s\",\"kind\":\"%s\"}".formatted(ticker, kind)
                : "{\"ticker\":\"%s\",\"kind\":\"%s\",\"threshold\":%s}".formatted(ticker, kind, threshold);
        return mvc.perform(post("/api/v1/alerts")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private ResultActions patchAlert(String id, String json) throws Exception {
        return mvc.perform(patch("/api/v1/alerts/" + id)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    // ---- Percent-change checks

    @Test
    void dailyMoveFiresOncePerDayAndStaysOn() throws Exception {
        LocalDate today = LocalDate.now(NEW_YORK);
        insertBar("AL6", today.minusDays(1), 95, 101, 100);
        insertBar("AL6", today, 104, 107, 106);
        create("AL6", "PERCENT_UP", "5").andExpect(status().isCreated());
        create("AL6", "PERCENT_DOWN", "5").andExpect(status().isCreated());

        // Up 6% against yesterday's close of 100: only the "up" alert fires
        assertThat(evaluator.checkDailyBars(List.of("AL6"))).isEqualTo(1);
        assertThat(evaluator.checkDailyBars(List.of("AL6"))).isZero();

        getWithToken("/api/v1/alerts/events", token)
                .andExpect(jsonPath("$.events.length()").value(1))
                .andExpect(jsonPath("$.events[0].kind").value("PERCENT_UP"))
                .andExpect(jsonPath("$.events[0].title").value("AL6 up 6% today"));
        getWithToken("/api/v1/alerts", token)
                .andExpect(jsonPath("$[?(@.kind == 'PERCENT_UP')].active").value(true))
                .andExpect(jsonPath("$[?(@.kind == 'PERCENT_DOWN')].active").value(true));
    }

    @Test
    void liveMoveIsMeasuredFromThePreviousCloseAndFiresOnce() throws Exception {
        LocalDate today = LocalDate.now(NEW_YORK);
        insertBar("AL7", today.minusDays(1), 95, 101, 100);
        create("AL7", "PERCENT_DOWN", "4").andExpect(status().isCreated());
        market.stub("/quote", finnhubQuote(95.5));

        // 95.50 is down 4.5% from 100
        assertThat(evaluator.checkLivePrices()).isEqualTo(1);
        assertThat(evaluator.checkLivePrices()).isZero();

        getWithToken("/api/v1/alerts/events", token)
                .andExpect(jsonPath("$.events.length()").value(1))
                .andExpect(jsonPath("$.events[0].title").value("AL7 down 4.5% today"))
                .andExpect(jsonPath("$.events[0].body").value(
                        "AL7 is down 4.5% today, from $100.00 to $95.50. Your alert is at 4%. "
                                + "Informational only, not investment advice."));
    }

    @Test
    void percentAlertsWorkOnFreeAndNeedAPercentFromZeroToHundred() throws Exception {
        create("AL8", "PERCENT_UP", "0").andExpect(status().isBadRequest());
        create("AL8", "PERCENT_UP", "150").andExpect(status().isBadRequest());
        create("AL8", "PERCENT_UP", null).andExpect(status().isBadRequest());
        create("AL8", "PERCENT_UP", "5").andExpect(status().isCreated());
        create("AL8", "PERCENT_DOWN", "100").andExpect(status().isCreated());
    }

    // ---- Score-move checks

    @Test
    void scoreMoveFiresWhenTheScoreMovesEnoughInItsDirectionAndIsProOnly() throws Exception {
        LocalDate today = LocalDate.now(NEW_YORK);
        create("AL9", "SCORE_RISES_BY", "5").andExpect(status().isForbidden());
        setPlan("PRO");
        create("AL9", "SCORE_RISES_BY", "5").andExpect(status().isCreated());
        create("AL9", "SCORE_FALLS_BY", "5").andExpect(status().isCreated());
        create("AL9", "SCORE_RISES_BY", "4").andExpect(status().isBadRequest());
        create("AL9", "SCORE_RISES_BY", "101").andExpect(status().isBadRequest());

        // Up 7 points: the rise alert fires, the fall alert doesn't
        assertThat(evaluator.onScoreChanged(new SignalScoreChanged("AL9", today, new BigDecimal("62"),
                new BigDecimal("55"), "BULLISH_SETUP", "NEUTRAL_SETUP"))).isEqualTo(1);
        // Down 3 points: neither fires
        assertThat(evaluator.onScoreChanged(new SignalScoreChanged("AL9", today, new BigDecimal("59"),
                new BigDecimal("62"), "BULLISH_SETUP", "BULLISH_SETUP"))).isZero();
        // Down 7 points the next day: the fall alert fires
        assertThat(evaluator.onScoreChanged(new SignalScoreChanged("AL9", today.plusDays(1), new BigDecimal("55"),
                new BigDecimal("62"), "NEUTRAL_SETUP", "BULLISH_SETUP"))).isEqualTo(1);

        getWithToken("/api/v1/alerts/events", token)
                .andExpect(jsonPath("$.events[?(@.kind == 'SCORE_RISES_BY')].title").value("AL9 score rose 7 points"))
                .andExpect(jsonPath("$.events[?(@.kind == 'SCORE_FALLS_BY')].title").value("AL9 score fell 7 points"));
        getWithToken("/api/v1/alerts", token)
                .andExpect(jsonPath("$[?(@.kind == 'SCORE_RISES_BY')].active").value(true));
    }

    private ResultActions registerDevice(String deviceToken, String platform) throws Exception {
        return mvc.perform(put("/api/v1/devices")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"%s\",\"platform\":\"%s\"}".formatted(deviceToken, platform)));
    }

    private void setPlan(String plan) {
        jdbc.update("UPDATE user_subscriptions SET plan_code = ? WHERE user_id = UUID_TO_BIN(?) AND status = 'ACTIVE'",
                plan, userId);
    }

    private void insertBar(String ticker, LocalDate day, double low, double high, double close) {
        jdbc.update("""
                INSERT INTO daily_bars (ticker, trade_date, open, high, low, close, volume, vwap, source)
                VALUES (?, ?, ?, ?, ?, ?, 1000000, NULL, 'TEST')
                """, ticker, day, close, high, low, close);
    }

    private int eventCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM alert_events WHERE user_id = UUID_TO_BIN(?)",
                Integer.class, userId);
    }
}
