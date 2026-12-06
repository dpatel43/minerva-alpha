package com.minerva.alpha.marketdata.provider.finnhub;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.core.ParameterizedTypeReference;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.minerva.alpha.marketdata.provider.CallPriority;
import com.minerva.alpha.marketdata.provider.CompanyProfile;
import com.minerva.alpha.marketdata.provider.FundamentalsProvider;
import com.minerva.alpha.marketdata.provider.KeyMetrics;
import com.minerva.alpha.marketdata.provider.NewsArticle;
import com.minerva.alpha.marketdata.provider.NewsProvider;
import com.minerva.alpha.marketdata.provider.ProviderClient;
import com.minerva.alpha.marketdata.provider.Quote;
import com.minerva.alpha.marketdata.provider.QuoteProvider;

/**
 * Finnhub REST API: quotes, company profiles, basic financials and company news. The API key is sent in the
 * {@code X-Finnhub-Token} header (set on the client), never in URLs.
 */
public class FinnhubClient implements QuoteProvider, FundamentalsProvider, NewsProvider {

    public static final String NAME = "finnhub";
    public static final String SOURCE = "FINNHUB";
    /** Values outside DECIMAL(19,6) are provider glitches. */
    private static final BigDecimal MAX_ABS = new BigDecimal("1e12");

    private final ProviderClient client;
    private final boolean configured;

    public FinnhubClient(ProviderClient client, boolean configured) {
        this.client = client;
        this.configured = configured;
    }

    @Override
    public boolean isConfigured() {
        return configured;
    }

    @Override
    public Optional<Quote> quote(String ticker) {
        // A user is waiting: may use the part of the limit kept from background jobs, and waits only briefly
        return toQuote(ticker, client.get(uri -> uri.path("/quote").queryParam("symbol", ticker).build(),
                ParameterizedTypeReference.forType(QuoteResponse.class), CallPriority.INTERACTIVE));
    }

    @Override
    public Optional<Quote> quote(String ticker, Duration maxWait) {
        return toQuote(ticker, client.get(uri -> uri.path("/quote").queryParam("symbol", ticker).build(),
                ParameterizedTypeReference.forType(QuoteResponse.class), CallPriority.BACKGROUND, maxWait));
    }

    private static Optional<Quote> toQuote(String ticker, QuoteResponse q) {
        // Finnhub answers unknown symbols with all zeros.
        if (q == null || q.current() == null || q.time() == null || q.time() == 0) {
            return Optional.empty();
        }
        return Optional.of(new Quote(ticker, q.current(), q.change(), q.changePercent(), q.open(), q.high(), q.low(),
                q.previousClose(), Instant.ofEpochSecond(q.time())));
    }

    @Override
    public Optional<CompanyProfile> profile(String ticker) {
        ProfileResponse p = client.get(uri -> uri.path("/stock/profile2").queryParam("symbol", ticker).build(),
                ProfileResponse.class);
        // Unknown symbols (and many funds) come back as {}.
        if (p == null || p.name() == null) {
            return Optional.empty();
        }
        return Optional.of(new CompanyProfile(ticker, p.name(), p.country(), p.industry(), p.exchange(), p.currency(),
                p.marketCapitalization(), p.shareOutstanding(), parseDate(p.ipo()), blankToNull(p.logo()),
                blankToNull(p.weburl())));
    }

    @Override
    public Optional<KeyMetrics> metrics(String ticker) {
        MetricResponse response = client.get(uri -> uri.path("/stock/metric")
                .queryParam("symbol", ticker)
                .queryParam("metric", "all")
                .build(), MetricResponse.class);
        if (response == null || response.metric() == null || response.metric().isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> m = response.metric();
        return Optional.of(new KeyMetrics(ticker,
                number(m, "peTTM", "peBasicExclExtraTTM"),
                number(m, "psTTM"),
                number(m, "pb", "pbQuarterly", "pbAnnual"),
                number(m, "epsTTM", "epsBasicExclExtraItemsTTM"),
                number(m, "revenueGrowthTTMYoy"),
                number(m, "grossMarginTTM"),
                number(m, "netProfitMarginTTM"),
                number(m, "roeTTM"),
                number(m, "totalDebt/totalEquityQuarterly", "totalDebt/totalEquityAnnual"),
                number(m, "currentDividendYieldTTM", "dividendYieldIndicatedAnnual"),
                number(m, "beta"),
                number(m, "52WeekHigh"),
                number(m, "52WeekLow"),
                m));
    }

    @Override
    public List<NewsArticle> companyNews(String ticker, LocalDate from, LocalDate to) {
        List<NewsResponse> news = client.get(uri -> uri.path("/company-news")
                .queryParam("symbol", ticker)
                .queryParam("from", from)
                .queryParam("to", to)
                .build(), new ParameterizedTypeReference<List<NewsResponse>>() {
                });
        if (news == null) {
            return List.of();
        }
        return news.stream()
                .filter(n -> n.id() != null && n.headline() != null && !n.headline().isBlank() && n.datetime() != null)
                .map(n -> new NewsArticle(SOURCE, n.id().toString(), ticker, n.headline(), blankToNull(n.summary()),
                        blankToNull(n.url()), blankToNull(n.source()), blankToNull(n.image()),
                        Instant.ofEpochSecond(n.datetime())))
                .toList();
    }

    private static BigDecimal number(Map<String, Object> metrics, String... keys) {
        for (String key : keys) {
            if (metrics.get(key) instanceof Number n) {
                BigDecimal value = new BigDecimal(n.toString());
                return value.abs().compareTo(MAX_ABS) < 0 ? value : null;
            }
        }
        return null;
    }

    private static LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    record QuoteResponse(
            @JsonProperty("c") BigDecimal current,
            @JsonProperty("d") BigDecimal change,
            @JsonProperty("dp") BigDecimal changePercent,
            @JsonProperty("h") BigDecimal high,
            @JsonProperty("l") BigDecimal low,
            @JsonProperty("o") BigDecimal open,
            @JsonProperty("pc") BigDecimal previousClose,
            @JsonProperty("t") Long time) {
    }

    record ProfileResponse(
            String name,
            String country,
            @JsonProperty("finnhubIndustry") String industry,
            String exchange,
            String currency,
            BigDecimal marketCapitalization,
            BigDecimal shareOutstanding,
            String ipo,
            String logo,
            String weburl) {
    }

    record MetricResponse(Map<String, Object> metric) {
    }

    record NewsResponse(Long id, String headline, String summary, String url, String source, String image,
            Long datetime) {
    }
}
