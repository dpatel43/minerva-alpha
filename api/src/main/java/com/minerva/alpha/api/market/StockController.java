package com.minerva.alpha.api.market;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.minerva.alpha.common.error.InvalidRequestException;
import com.minerva.alpha.common.market.Tickers;
import com.minerva.alpha.marketdata.provider.DailyBar;
import com.minerva.alpha.marketdata.provider.Quote;
import com.minerva.alpha.marketdata.query.QuoteService;
import com.minerva.alpha.marketdata.query.StockOverview;
import com.minerva.alpha.marketdata.query.StockQueryService;
import com.minerva.alpha.marketdata.store.StoredNews;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/stocks/{ticker}")
@Tag(name = "Market data")
@SecurityRequirement(name = "bearer")
class StockController {

    private static final ZoneId MARKET_ZONE = ZoneId.of("America/New_York");
    private static final int MAX_NEWS = 50;

    private final StockQueryService stocks;
    private final QuoteService quotes;
    private final Clock clock;

    StockController(StockQueryService stocks, QuoteService quotes, Clock clock) {
        this.stocks = stocks;
        this.quotes = quotes;
        this.clock = clock;
    }

    @GetMapping
    @Operation(summary = "Company profile, key metrics and latest daily close")
    StockOverview overview(@PathVariable String ticker) {
        return stocks.overview(Tickers.normalize(ticker));
    }

    @GetMapping("/quote")
    @Operation(summary = "Current quote (cached for a minute)")
    Quote quote(@PathVariable String ticker) {
        return quotes.quote(Tickers.normalize(ticker));
    }

    @GetMapping("/bars")
    @Operation(summary = "Daily bars, oldest first. Defaults to the last year; at most 2 years per request")
    List<DailyBar> bars(@PathVariable String ticker,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        LocalDate end = to != null ? to : LocalDate.now(clock.withZone(MARKET_ZONE));
        LocalDate start = from != null ? from : end.minusYears(1);
        if (start.isAfter(end)) {
            throw new InvalidRequestException("from must not be after to");
        }
        if (start.isBefore(end.minusYears(2))) {
            throw new InvalidRequestException("At most 2 years of bars per request");
        }
        return stocks.bars(Tickers.normalize(ticker), start, end);
    }

    @GetMapping("/news")
    @Operation(summary = "Recent news articles, newest first")
    List<StoredNews> news(@PathVariable String ticker, @RequestParam(defaultValue = "20") int limit) {
        if (limit < 1 || limit > MAX_NEWS) {
            throw new InvalidRequestException("limit must be between 1 and " + MAX_NEWS);
        }
        return stocks.news(Tickers.normalize(ticker), limit);
    }
}
