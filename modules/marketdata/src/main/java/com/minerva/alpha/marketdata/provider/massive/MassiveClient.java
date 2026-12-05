package com.minerva.alpha.marketdata.provider.massive;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.minerva.alpha.marketdata.provider.DailyBar;
import com.minerva.alpha.marketdata.provider.PriceHistoryProvider;
import com.minerva.alpha.marketdata.provider.ProviderClient;
import com.minerva.alpha.marketdata.provider.SymbolDirectory;
import com.minerva.alpha.marketdata.provider.SymbolInfo;

/**
 * Massive (formerly Polygon.io) REST API: the US symbol list and end-of-day bars. The API key is sent in the
 * {@code Authorization} header (set on the client), never in URLs.
 */
public class MassiveClient implements SymbolDirectory, PriceHistoryProvider {

    public static final String NAME = "massive";
    public static final String SOURCE = "MASSIVE";
    private static final int TICKER_PAGE_SIZE = 1000;
    /** Massive's bar timestamps are the start of the day in New York. */
    private static final ZoneId MARKET_ZONE = ZoneId.of("America/New_York");

    private final ProviderClient client;
    private final boolean configured;

    public MassiveClient(ProviderClient client, boolean configured) {
        this.client = client;
        this.configured = configured;
    }

    @Override
    public boolean isConfigured() {
        return configured;
    }

    @Override
    public List<SymbolInfo> listUsStocks() {
        List<SymbolInfo> symbols = new ArrayList<>();
        String cursor = null;
        do {
            String pageCursor = cursor;
            TickersResponse page = client.get(uri -> {
                uri.path("/v3/reference/tickers")
                        .queryParam("market", "stocks")
                        .queryParam("active", "true")
                        .queryParam("limit", TICKER_PAGE_SIZE);
                if (pageCursor != null) {
                    uri.queryParam("cursor", pageCursor);
                }
                return uri.build();
            }, TickersResponse.class);
            if (page == null || page.results() == null) {
                break;
            }
            for (TickerResult t : page.results()) {
                if (t.ticker() != null && !t.ticker().isBlank()) {
                    symbols.add(new SymbolInfo(t.ticker(), t.name(), t.primaryExchange(), t.type(),
                            t.currencyName() == null ? null : t.currencyName().toUpperCase(Locale.ROOT)));
                }
            }
            cursor = cursorOf(page.nextUrl());
        } while (cursor != null);
        return symbols;
    }

    @Override
    public List<DailyBar> dailyBars(String ticker, LocalDate from, LocalDate to) {
        AggregatesResponse response = client.get(uri -> uri
                .path("/v2/aggs/ticker/{ticker}/range/1/day/{from}/{to}")
                .queryParam("adjusted", "true")
                .queryParam("sort", "asc")
                .queryParam("limit", 50000)
                .build(ticker, from, to), AggregatesResponse.class);
        if (response == null || response.results() == null) {
            return List.of();
        }
        return response.results().stream().map(bar -> bar.toDailyBar(ticker)).toList();
    }

    @Override
    public Map<String, DailyBar> marketDay(LocalDate date) {
        AggregatesResponse response = client.get(uri -> uri
                .path("/v2/aggs/grouped/locale/us/market/stocks/{date}")
                .queryParam("adjusted", "true")
                .build(date), AggregatesResponse.class);
        Map<String, DailyBar> bars = new LinkedHashMap<>();
        if (response != null && response.results() != null) {
            for (AggregateBar bar : response.results()) {
                if (bar.ticker() != null) {
                    bars.put(bar.ticker(), bar.toDailyBar(bar.ticker()));
                }
            }
        }
        return bars;
    }

    /** Massive returns the next page as a full URL; only its cursor is used, so the key never goes elsewhere. */
    static String cursorOf(String nextUrl) {
        if (nextUrl == null || nextUrl.isBlank()) {
            return null;
        }
        return UriComponentsBuilder.fromUriString(nextUrl).build().getQueryParams().getFirst("cursor");
    }

    record TickersResponse(List<TickerResult> results, @JsonProperty("next_url") String nextUrl) {
    }

    record TickerResult(
            String ticker,
            String name,
            String type,
            @JsonProperty("primary_exchange") String primaryExchange,
            @JsonProperty("currency_name") String currencyName) {
    }

    record AggregatesResponse(List<AggregateBar> results) {
    }

    /** {@code T} is only set in grouped (whole market) responses. {@code t} is epoch millis. */
    record AggregateBar(
            @JsonProperty("T") String ticker,
            @JsonProperty("o") BigDecimal open,
            @JsonProperty("h") BigDecimal high,
            @JsonProperty("l") BigDecimal low,
            @JsonProperty("c") BigDecimal close,
            @JsonProperty("v") BigDecimal volume,
            @JsonProperty("vw") BigDecimal vwap,
            @JsonProperty("t") long timestamp) {

        DailyBar toDailyBar(String forTicker) {
            LocalDate date = Instant.ofEpochMilli(timestamp).atZone(MARKET_ZONE).toLocalDate();
            long vol = volume == null ? 0 : volume.longValue();
            return new DailyBar(forTicker, date, open, high, low, close, vol, vwap);
        }
    }
}
