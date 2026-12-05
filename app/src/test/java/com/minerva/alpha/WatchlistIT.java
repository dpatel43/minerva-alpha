package com.minerva.alpha;

import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.finnhubMetrics;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.finnhubNews;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.finnhubProfile;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.massiveAggregates;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.massiveBar;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

class WatchlistIT extends IntegrationTest {

    private static final List<String> TICKERS = List.of("WL1", "WL2", "WL3", "WL4", "WL5", "WL6", "WLNEW");

    @Autowired
    JdbcTemplate jdbc;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        market.reset();
        for (String ticker : TICKERS) {
            jdbc.update("""
                    INSERT INTO symbols (ticker, name, exchange, type, currency, active, tracked, created_at, updated_at)
                    VALUES (?, ?, 'XNAS', 'CS', 'USD', TRUE, TRUE, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)) AS n
                    ON DUPLICATE KEY UPDATE active = TRUE, tracked = TRUE
                    """, ticker, ticker + " Corp");
        }
        token = field(signInWithGoogle(idp.googleToken(GOOGLE_CLIENT).build()), "accessToken");
    }

    private ResultActions add(String ticker) throws Exception {
        return mvc.perform(post("/api/v1/watchlist")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"ticker\":\"%s\"}".formatted(ticker)));
    }

    @Test
    void addListAndRemove() throws Exception {
        add("wl1").andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].ticker").value("WL1"))
                .andExpect(jsonPath("$[0].name").value("WL1 Corp"));
        add("WL1").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        add("WL2").andExpect(status().isCreated());

        getWithToken("/api/v1/watchlist", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].ticker").value(org.hamcrest.Matchers.contains("WL1", "WL2")));

        mvc.perform(delete("/api/v1/watchlist/WL1").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNoContent());
        getWithToken("/api/v1/watchlist", token)
                .andExpect(jsonPath("$[*].ticker").value(org.hamcrest.Matchers.contains("WL2")));
    }

    @Test
    void freePlanAllowsFiveSymbols() throws Exception {
        for (String ticker : TICKERS.subList(0, 5)) {
            add(ticker).andExpect(status().isCreated());
        }
        add("WL6").andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Plan limit reached"));
    }

    @Test
    void unknownAndInvalidTickersAreRejected() throws Exception {
        add("ZZZZ").andExpect(status().isNotFound());
        add("not a ticker").andExpect(status().isBadRequest());
        add("").andExpect(status().isBadRequest());
    }

    @Test
    void deletingAccountClearsWatchlist() throws Exception {
        add("WL3").andExpect(status().isCreated());
        String userId = field(getWithToken("/api/v1/me", token).andReturn().getResponse().getContentAsString(), "id");

        mvc.perform(delete("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM watchlist_items WHERE user_id = UUID_TO_BIN(?)", Integer.class, userId))
                .isZero();
    }

    @Test
    void addingUntrackedSymbolLoadsItsDataThroughKafka() throws Exception {
        jdbc.update("UPDATE symbols SET tracked = FALSE, history_loaded_through = NULL WHERE ticker = 'WLNEW'");
        LocalDate day = LocalDate.of(2025, 6, 2);
        market.stub("/v2/aggs/ticker/WLNEW/range/1/day/*", massiveAggregates(massiveBar(null, day, 50)));
        market.stub("/stock/profile2", finnhubProfile("WLNEW"));
        market.stub("/stock/metric", finnhubMetrics());
        market.stub("/company-news", finnhubNews(900));

        add("WLNEW").andExpect(status().isCreated());

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            assertThat(jdbc.queryForObject("SELECT tracked FROM symbols WHERE ticker = 'WLNEW'", Boolean.class))
                    .isTrue();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM news_articles WHERE ticker = 'WLNEW'",
                    Integer.class)).isEqualTo(1);
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM daily_bars WHERE ticker = 'WLNEW'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT name FROM company_profiles WHERE ticker = 'WLNEW'", String.class))
                .isEqualTo("WLNEW Inc");
        getWithToken("/api/v1/watchlist", token)
                .andExpect(jsonPath("$[0].lastClose").value(50.0))
                .andExpect(jsonPath("$[0].tradeDate").value("2025-06-02"));
    }
}
