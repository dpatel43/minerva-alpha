package com.minerva.alpha;

import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.finnhubMetrics;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.finnhubNews;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.finnhubProfile;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.finnhubQuote;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.massiveAggregates;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.massiveBar;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.massiveTickers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.minerva.alpha.marketdata.ingest.MarketDataJobs;
import com.minerva.alpha.marketdata.testing.FakeMarketDataServer;

class MarketDataIT extends IntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    @Autowired
    MarketDataJobs jobs;

    @Autowired
    JdbcTemplate jdbc;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        market.reset();
        jdbc.update("DELETE FROM daily_bars");
        jdbc.update("UPDATE symbols SET tracked = FALSE");
        market.stub("/v3/reference/tickers", massiveTickers(null, "AAPL", "MSFT", "GOOG"));
        jobs.syncSymbols();
        token = field(signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).build()), "accessToken");
    }

    private void track(String... tickers) {
        for (String ticker : tickers) {
            jdbc.update("UPDATE symbols SET tracked = TRUE WHERE ticker = ?", ticker);
        }
    }

    private int barCount(String ticker) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM daily_bars WHERE ticker = ?", Integer.class, ticker);
    }

    @Test
    void symbolSyncStoresListAndMarksMissingSymbolsInactive() {
        market.stub("/v3/reference/tickers", massiveTickers(null, "AAPL", "MSFT"));

        jobs.syncSymbols();

        assertThat(jdbc.queryForObject("SELECT active FROM symbols WHERE ticker = 'MSFT'", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT active FROM symbols WHERE ticker = 'GOOG'", Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("SELECT currency FROM symbols WHERE ticker = 'AAPL'", String.class))
                .isEqualTo("USD");
    }

    @Test
    void dailyBarsAreSavedOnlyForTrackedSymbolsAndRerunsAreSafe() {
        track("AAPL");
        LocalDate today = LocalDate.now(NEW_YORK);
        List<LocalDate> weekdays = new ArrayList<>();
        for (LocalDate day = today.minusDays(7); !day.isAfter(today); day = day.plusDays(1)) {
            market.stub("/v2/aggs/grouped/locale/us/market/stocks/" + day,
                    massiveAggregates(massiveBar("AAPL", day, 100), massiveBar("MSFT", day, 400)));
            if (!day.isBefore(today.minusDays(5)) && day.getDayOfWeek().getValue() < DayOfWeek.SATURDAY.getValue()) {
                weekdays.add(day);
            }
        }

        jobs.ingestDailyBars();
        int saved = barCount("AAPL");
        jobs.ingestDailyBars();

        assertThat(saved).isEqualTo(Math.min(weekdays.size(), 5));
        assertThat(barCount("AAPL")).isEqualTo(saved);
        assertThat(barCount("MSFT")).isZero();
    }

    @Test
    void historyBackfillRunsOncePerSymbol() {
        track("MSFT");
        LocalDate day = LocalDate.of(2025, 6, 2);
        market.stub("/v2/aggs/ticker/MSFT/range/1/day/*",
                massiveAggregates(massiveBar(null, day, 400), massiveBar(null, day.plusDays(1), 402)));

        jobs.backfillHistory();
        jobs.backfillHistory();

        assertThat(barCount("MSFT")).isEqualTo(2);
        assertThat(market.requestCountStartingWith("/v2/aggs/ticker/MSFT/")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT history_loaded_through FROM symbols WHERE ticker = 'MSFT'",
                LocalDate.class)).isEqualTo(LocalDate.now(NEW_YORK));
    }

    @Test
    void historyBackfillAlsoLoadsProfileMetricsAndNews() {
        track("MSFT");
        jdbc.update("UPDATE symbols SET history_loaded_through = NULL WHERE ticker = 'MSFT'");
        for (String table : List.of("company_profiles", "key_metrics", "news_articles")) {
            jdbc.update("DELETE FROM " + table + " WHERE ticker = 'MSFT'");
        }
        LocalDate day = LocalDate.of(2025, 6, 2);
        market.stub("/v2/aggs/ticker/MSFT/range/1/day/*", massiveAggregates(massiveBar(null, day, 400)));
        market.stub("/stock/profile2", finnhubProfile("MSFT"));
        market.stub("/stock/metric", finnhubMetrics());
        market.stub("/company-news", finnhubNews(201, 202));

        jobs.backfillHistory();
        jobs.backfillHistory();

        for (String table : List.of("company_profiles", "key_metrics")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE ticker = 'MSFT'", Integer.class))
                    .as(table).isEqualTo(1);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM news_articles WHERE ticker = 'MSFT'", Integer.class))
                .isEqualTo(2);
        // Only once: the second run finds the history loaded and skips the symbol
        assertThat(market.requestCount("/stock/profile2")).isEqualTo(1);
        assertThat(market.requestCount("/company-news")).isEqualTo(1);
    }

    @Test
    void historyFailureSkipsTheOtherCallsUntilItSucceeds() {
        track("MSFT");
        jdbc.update("UPDATE symbols SET history_loaded_through = NULL WHERE ticker = 'MSFT'");
        market.stub("/v2/aggs/ticker/MSFT/range/1/day/*", new FakeMarketDataServer.Response(500, "{}"));

        jobs.backfillHistory();

        assertThat(market.requestCountStartingWith("/v2/aggs/ticker/MSFT/")).isPositive();
        assertThat(market.requestCount("/stock/profile2")).isZero();
        assertThat(market.requestCount("/company-news")).isZero();
        assertThat(jdbc.queryForObject("SELECT history_loaded_through FROM symbols WHERE ticker = 'MSFT'",
                LocalDate.class)).isNull();
    }

    @Test
    void newsDuplicatesAreSkipped() throws Exception {
        track("GOOG");
        market.stub("/company-news", finnhubNews(101, 102));
        jobs.refreshNews();
        market.stub("/company-news", finnhubNews(101, 102, 103));
        jobs.refreshNews();

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM news_articles WHERE ticker = 'GOOG'", Integer.class))
                .isEqualTo(3);
        getWithToken("/api/v1/stocks/GOOG/news?limit=2", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].headline").value("Headline 103"));
    }

    @Test
    void overviewShowsFundamentalsAndLatestClose() throws Exception {
        track("AAPL");
        market.stub("/stock/profile2", finnhubProfile("AAPL"));
        market.stub("/stock/metric", finnhubMetrics());
        LocalDate day = LocalDate.of(2025, 6, 2);
        market.stub("/v2/aggs/ticker/AAPL/range/1/day/*",
                massiveAggregates(massiveBar(null, day, 200), massiveBar(null, day.plusDays(1), 210)));
        jobs.refreshFundamentals();
        jobs.backfillHistory();

        getWithToken("/api/v1/stocks/aapl", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.symbol.ticker").value("AAPL"))
                .andExpect(jsonPath("$.profile.industry").value("Technology"))
                .andExpect(jsonPath("$.metrics.peTtm").value(35.2))
                .andExpect(jsonPath("$.latest.bar.close").value(210.0))
                .andExpect(jsonPath("$.latest.change").value(10.0))
                .andExpect(jsonPath("$.latest.changePercent").value(5.0));
        getWithToken("/api/v1/stocks/AAPL/bars?from=2025-06-01&to=2025-06-30", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].tradeDate").value("2025-06-02"));
    }

    @Test
    void quotesAreCached() throws Exception {
        market.stub("/quote", finnhubQuote(321.5));

        getWithToken("/api/v1/stocks/MSFT/quote", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.price").value(321.5));
        getWithToken("/api/v1/stocks/MSFT/quote", token).andExpect(status().isOk());

        assertThat(market.requestCount("/quote")).isEqualTo(1);
    }

    @Test
    void searchFindsByTickerOrNamePrefix() throws Exception {
        getWithToken("/api/v1/symbols?query=ms", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].ticker").value("MSFT"));
        mvc.perform(get("/api/v1/symbols").param("query", "AAPL I")
                        .header(org.springframework.http.HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("AAPL Inc."));
    }

    @Test
    void badRequestsAreRejected() throws Exception {
        getWithToken("/api/v1/stocks/NOPE", token).andExpect(status().isNotFound());
        getWithToken("/api/v1/stocks/$$$", token).andExpect(status().isBadRequest());
        getWithToken("/api/v1/stocks/AAPL/bars?from=2020-01-01&to=2025-01-01", token)
                .andExpect(status().isBadRequest());
        getWithToken("/api/v1/stocks/AAPL/news?limit=500", token).andExpect(status().isBadRequest());
    }

    @Test
    void marketEndpointsRequireSignIn() throws Exception {
        for (String path : List.of("/api/v1/symbols?query=a", "/api/v1/stocks/AAPL", "/api/v1/stocks/AAPL/quote",
                "/api/v1/stocks/AAPL/bars", "/api/v1/stocks/AAPL/news", "/api/v1/watchlist")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }
}
