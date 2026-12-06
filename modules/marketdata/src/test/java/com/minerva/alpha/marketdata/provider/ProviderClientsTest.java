package com.minerva.alpha.marketdata.provider;

import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.finnhubMetrics;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.finnhubNews;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.finnhubProfile;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.finnhubQuote;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.massiveAggregates;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.massiveBar;
import static com.minerva.alpha.marketdata.testing.FakeMarketDataServer.massiveTickers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import com.minerva.alpha.common.error.UpstreamUnavailableException;
import com.minerva.alpha.marketdata.MarketDataProperties;
import com.minerva.alpha.marketdata.provider.finnhub.FinnhubClient;
import com.minerva.alpha.marketdata.provider.massive.MassiveClient;
import com.minerva.alpha.marketdata.testing.FakeMarketDataServer;
import com.minerva.alpha.marketdata.testing.FakeMarketDataServer.Response;

class ProviderClientsTest {

    private static final FakeMarketDataServer server = FakeMarketDataServer.start();
    private static final MarketDataProperties.Retry RETRY = new MarketDataProperties.Retry(3, Duration.ofMillis(1));

    private final MassiveClient massive = new MassiveClient(client("massive", "Authorization", "Bearer key-m"), true);
    private final FinnhubClient finnhub = new FinnhubClient(client("finnhub", "X-Finnhub-Token", "key-f"), true);

    private static ProviderClient client(String name, String header, String value) {
        RestClient rest = RestClient.builder().baseUrl(server.baseUrl()).defaultHeader(header, value).build();
        return new ProviderClient(name, rest, ProviderThrottle.NONE,
                new MarketDataProperties.Provider(null, null, 1000, 1000, null, Duration.ofSeconds(3),
                        Duration.ofMinutes(10)),
                RETRY);
    }

    @BeforeEach
    void reset() {
        server.reset();
    }

    @AfterAll
    static void stop() {
        server.stop();
    }

    @Test
    void massiveTickersFollowsCursorAndKeepsKeyInHeader() {
        server.stub("/v3/reference/tickers",
                new Response(200, massiveTickers("https://elsewhere.example/v3/reference/tickers?cursor=abc", "AAPL")),
                new Response(200, massiveTickers(null, "MSFT")));

        List<SymbolInfo> symbols = massive.listUsStocks();

        assertThat(symbols).containsExactly(
                new SymbolInfo("AAPL", "AAPL Inc.", "XNAS", "CS", "USD"),
                new SymbolInfo("MSFT", "MSFT Inc.", "XNAS", "CS", "USD"));
        assertThat(server.requests()).hasSize(2).allSatisfy(r -> {
            assertThat(r.authorization()).isEqualTo("Bearer key-m");
            assertThat(r.query()).doesNotContain("key-m");
        });
        assertThat(server.requests().get(1).query()).contains("cursor=abc");
    }

    @Test
    void massiveDailyBarsMapsToMarketDates() {
        LocalDate day = LocalDate.of(2026, 12, 1);
        server.stub("/v2/aggs/ticker/AAPL/range/1/day/2026-11-01/2026-12-02",
                massiveAggregates(massiveBar(null, day, 100.5), massiveBar(null, day.plusDays(1), 101)));

        List<DailyBar> bars = massive.dailyBars("AAPL", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 2));

        assertThat(bars).hasSize(2);
        assertThat(bars.getFirst()).isEqualTo(new DailyBar("AAPL", day, new BigDecimal("99.5"), new BigDecimal("101.5"),
                new BigDecimal("98.5"), new BigDecimal("100.5"), 1234567, new BigDecimal("100.5")));
        assertThat(bars.get(1).tradeDate()).isEqualTo(day.plusDays(1));
    }

    @Test
    void massiveMarketDayIsKeyedByTickerAndEmptyOnHolidays() {
        LocalDate day = LocalDate.of(2026, 12, 1);
        server.stub("/v2/aggs/grouped/locale/us/market/stocks/2026-12-01",
                massiveAggregates(massiveBar("AAPL", day, 100), massiveBar("MSFT", day, 400)));
        server.stub("/v2/aggs/grouped/locale/us/market/stocks/2026-12-25", "{\"status\":\"OK\",\"resultsCount\":0}");

        Map<String, DailyBar> market = massive.marketDay(day);

        assertThat(market).containsOnlyKeys("AAPL", "MSFT");
        assertThat(market.get("MSFT").close()).isEqualByComparingTo("400");
        assertThat(massive.marketDay(LocalDate.of(2026, 12, 25))).isEmpty();
    }

    @Test
    void rateLimitedCallsAreRetried() {
        server.stub("/quote", new Response(429, "{\"error\":\"limit\"}"), new Response(200, finnhubQuote(190)));

        Quote quote = finnhub.quote("AAPL").orElseThrow();

        assertThat(quote.price()).isEqualByComparingTo("190");
        assertThat(quote.timestamp()).isEqualTo(Instant.ofEpochSecond(1733000000));
        assertThat(server.requestCount("/quote")).isEqualTo(2);
        assertThat(server.requests()).allSatisfy(r -> assertThat(r.finnhubToken()).isEqualTo("key-f"));
    }

    @Test
    void persistentServerErrorsGiveUpAfterMaxAttempts() {
        server.stub("/quote", new Response(503, "{}"));

        assertThatThrownBy(() -> finnhub.quote("AAPL")).isInstanceOf(UpstreamUnavailableException.class);
        assertThat(server.requestCount("/quote")).isEqualTo(3);
    }

    @Test
    void rejectedKeyIsNotRetried() {
        server.stub("/stock/profile2", new Response(401, "{\"error\":\"Invalid API key\"}"));

        assertThatThrownBy(() -> finnhub.profile("AAPL")).isInstanceOf(ProviderAccessDeniedException.class);
        assertThat(server.requestCount("/stock/profile2")).isEqualTo(1);
    }

    @Test
    void unknownSymbolsGiveEmptyResults() {
        server.stub("/quote", "{\"c\":0,\"d\":null,\"dp\":null,\"h\":0,\"l\":0,\"o\":0,\"pc\":0,\"t\":0}");
        server.stub("/stock/profile2", "{}");
        server.stub("/stock/metric", "{\"metric\":{},\"series\":{}}");

        assertThat(finnhub.quote("NOPE")).isEmpty();
        assertThat(finnhub.profile("NOPE")).isEmpty();
        assertThat(finnhub.metrics("NOPE")).isEmpty();
    }

    @Test
    void finnhubProfileAndMetricsAreMapped() {
        server.stub("/stock/profile2", finnhubProfile("AAPL"));
        server.stub("/stock/metric", finnhubMetrics());

        CompanyProfile profile = finnhub.profile("AAPL").orElseThrow();
        KeyMetrics metrics = finnhub.metrics("AAPL").orElseThrow();

        assertThat(profile.name()).isEqualTo("AAPL Inc");
        assertThat(profile.industry()).isEqualTo("Technology");
        assertThat(profile.ipoDate()).isEqualTo(LocalDate.of(1980, 12, 12));
        assertThat(profile.marketCapMillions()).isEqualByComparingTo("3500000.5");
        assertThat(metrics.peTtm()).isEqualByComparingTo("35.2");
        assertThat(metrics.pb()).isEqualByComparingTo("50.3");
        assertThat(metrics.debtToEquity()).isEqualByComparingTo("1.8");
        assertThat(metrics.high52w()).isEqualByComparingTo("260.1");
        assertThat(metrics.raw()).containsEntry("beta", 1.2);
    }

    @Test
    void finnhubNewsIsMapped() {
        server.stub("/company-news", finnhubNews(7, 8));

        List<NewsArticle> news = finnhub.companyNews("AAPL", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3));

        assertThat(news).extracting(NewsArticle::providerId).containsExactly("7", "8");
        assertThat(news.getFirst().imageUrl()).isNull();
        assertThat(news.getFirst().publishedAt()).isEqualTo(Instant.ofEpochSecond(1733000007));
        assertThat(server.requests().getFirst().query()).contains("from=2026-12-01", "to=2026-12-03");
    }
}
