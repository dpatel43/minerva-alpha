package com.minerva.alpha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.DayOfWeek;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.minerva.alpha.common.event.market.DailyBarsIngested;
import com.minerva.alpha.common.event.market.SignalScoreChanged;
import com.minerva.alpha.signals.service.SignalService;

@RecordApplicationEvents
class SignalsIT extends IntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    SignalService signals;

    @Autowired
    ApplicationEventPublisher publisher;

    @Autowired
    ApplicationEvents events;

    @BeforeEach
    void setUp() {
        for (String ticker : List.of("SPY", "SIGUP", "SIGDN", "SIGKF")) {
            jdbc.update("""
                    INSERT INTO symbols (ticker, name, exchange, type, currency, active, tracked, created_at, updated_at)
                    VALUES (?, ?, 'XNAS', 'CS', 'USD', TRUE, TRUE, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)) AS n
                    ON DUPLICATE KEY UPDATE active = TRUE, tracked = TRUE
                    """, ticker, ticker + " Corp");
        }
        jdbc.update("DELETE FROM signal_scores WHERE ticker IN ('SIGUP', 'SIGDN', 'SIGKF')");
        insertBars("SPY", 0.0005);
        insertBars("SIGUP", 0.004);
        insertBars("SIGDN", -0.004);
    }

    /** 300 weekdays up to today, compounding {@code dailyChange} with a zig-zag. */
    private void insertBars(String ticker, double dailyChange) {
        jdbc.update("DELETE FROM daily_bars WHERE ticker = ?", ticker);
        LocalDate day = LocalDate.now(NEW_YORK);
        double[] closes = new double[300];
        double price = 100;
        for (int i = 0; i < closes.length; i++) {
            price *= 1 + dailyChange + (i % 2 == 0 ? 0.004 : -0.004);
            closes[i] = price;
        }
        for (int i = closes.length - 1; i >= 0; i--) {
            while (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) {
                day = day.minusDays(1);
            }
            double c = closes[i];
            jdbc.update("""
                    INSERT INTO daily_bars (ticker, trade_date, open, high, low, close, volume, vwap, source)
                    VALUES (?, ?, ?, ?, ?, ?, 1000000, NULL, 'TEST')
                    """, ticker, day, c, c * 1.01, c * 0.99, c);
            day = day.minusDays(1);
        }
    }

    private static RequestPostProcessor plan(String plan) {
        return jwt().jwt(j -> j.claim("plan", plan));
    }

    @Test
    void scoresAreSavedAndReplacedForTheSameDay() {
        signals.recalculate("SIGUP");
        signals.recalculate("SIGUP");

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM signal_scores WHERE ticker = 'SIGUP'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT label FROM signal_scores WHERE ticker = 'SIGUP'", String.class))
                .isIn("BULLISH", "STRONG_BULLISH_SETUP");
    }

    @Test
    void changedScoresPublishAnEventOnlyWhenTheyMove() {
        signals.recalculate("SIGDN");
        signals.recalculate("SIGDN");

        List<SignalScoreChanged> changes = events.stream(SignalScoreChanged.class)
                .filter(e -> e.ticker().equals("SIGDN")).toList();
        assertThat(changes).hasSize(1);
        assertThat(changes.getFirst().previousTotal()).isNull();
        assertThat(changes.getFirst().label()).isIn("BEARISH", "STRONG_BEARISH");
    }

    @Test
    void newBarsEventRescoresThroughKafka() {
        insertBars("SIGKF", 0.002);

        publisher.publishEvent(new DailyBarsIngested(LocalDate.now(NEW_YORK), LocalDate.now(NEW_YORK),
                List.of("SIGKF")));

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(
                jdbc.queryForObject("SELECT COUNT(*) FROM signal_scores WHERE ticker = 'SIGKF'", Integer.class))
                .isEqualTo(1));
    }

    @Test
    void detailsDependOnThePlan() throws Exception {
        signals.recalculate("SIGUP");

        mvc.perform(get("/api/v1/stocks/sigup/signal").with(plan("FREE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").isNumber())
                .andExpect(jsonPath("$.parts.TECHNICAL.score").isNumber())
                .andExpect(jsonPath("$.factors").doesNotExist())
                .andExpect(jsonPath("$.upgradeTo").value("PRO"))
                .andExpect(jsonPath("$.disclaimer").isString());
        mvc.perform(get("/api/v1/stocks/SIGUP/signal").with(plan("PRO")))
                .andExpect(jsonPath("$.factors[?(@.part == 'TECHNICAL')]").isNotEmpty())
                .andExpect(jsonPath("$.factors[?(@.part == 'SENTIMENT')]").isEmpty())
                .andExpect(jsonPath("$.upgradeTo").value("PREMIUM"));
        mvc.perform(get("/api/v1/stocks/SIGUP/signal").with(plan("PREMIUM")))
                .andExpect(jsonPath("$.factors[?(@.part == 'SENTIMENT')]").isNotEmpty())
                .andExpect(jsonPath("$.upgradeTo").doesNotExist());
        mvc.perform(get("/api/v1/stocks/NOSCORE/signal").with(plan("FREE"))).andExpect(status().isNotFound());
    }

    @Test
    void historyIsProAndScannerIsPremium() throws Exception {
        signals.recalculate("SIGUP");
        signals.recalculate("SIGDN");

        mvc.perform(get("/api/v1/stocks/SIGUP/signal/history").with(plan("FREE"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/stocks/SIGUP/signal/history").with(plan("PRO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].total").isNumber());
        mvc.perform(get("/api/v1/signals/top").with(plan("PRO"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/signals/top?limit=50").with(plan("PREMIUM")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.ticker == 'SIGUP')]").isNotEmpty());
    }

    @Test
    void watchlistShowsScores() throws Exception {
        signals.recalculate("SIGUP");
        String token = field(signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).build()), "accessToken");

        mvc.perform(post("/api/v1/watchlist").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ticker\":\"SIGUP\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].score").isNumber())
                .andExpect(jsonPath("$[0].label").isString());
    }

    @Test
    void backtestIsAdminOnlyAndReportsBothPeriods() throws Exception {
        String body = """
                {"from":"%s","to":"%s","holdDays":[5]}""".formatted(
                LocalDate.now(NEW_YORK).minusDays(200), LocalDate.now(NEW_YORK).minusDays(10));
        mvc.perform(post("/api/v1/admin/backtests").with(plan("PREMIUM"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        RequestPostProcessor admin = jwt().jwt(j -> j.claim("plan", "FREE"))
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
        String created = mvc.perform(post("/api/v1/admin/backtests").with(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) com.jayway.jsonpath.JsonPath.read(created, "$.id")).longValue();

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() ->
                mvc.perform(get("/api/v1/admin/backtests/" + id).with(admin))
                        .andExpect(jsonPath("$.status").value("DONE")));
        mvc.perform(get("/api/v1/admin/backtests/" + id).with(admin))
                .andExpect(jsonPath("$.report.scoredParts").value("TECHNICAL+MOMENTUM"))
                .andExpect(jsonPath("$.report.inSample.byHoldDays.5").isArray())
                .andExpect(jsonPath("$.report.outOfSample.byHoldDays.5").isArray());
    }
}
