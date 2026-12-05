package com.minerva.alpha.api.watchlist;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.minerva.alpha.marketdata.query.StockOverview;
import com.minerva.alpha.marketdata.query.StockQueryService;
import com.minerva.alpha.marketdata.query.SymbolSummary;
import com.minerva.alpha.signals.service.SignalService;
import com.minerva.alpha.signals.store.StoredScore;
import com.minerva.alpha.watchlist.WatchlistService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

@RestController
@RequestMapping("/api/v1/watchlist")
@Tag(name = "Watchlist")
@SecurityRequirement(name = "bearer")
class WatchlistController {

    private final WatchlistService watchlist;
    private final StockQueryService stocks;
    private final SignalService signals;

    WatchlistController(WatchlistService watchlist, StockQueryService stocks, SignalService signals) {
        this.watchlist = watchlist;
        this.stocks = stocks;
        this.signals = signals;
    }

    @GetMapping
    @Operation(summary = "The user's watchlist with each symbol's latest close and day change")
    List<WatchlistEntry> list(@AuthenticationPrincipal Jwt jwt) {
        return entries(userId(jwt));
    }

    @PostMapping
    @Operation(summary = "Add a symbol (201 if added, 200 if already there; 409 at the plan's limit)")
    ResponseEntity<List<WatchlistEntry>> add(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AddRequest request) {
        UUID userId = userId(jwt);
        boolean added = watchlist.add(userId, request.ticker());
        return ResponseEntity.status(added ? HttpStatus.CREATED : HttpStatus.OK).body(entries(userId));
    }

    @DeleteMapping("/{ticker}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Remove a symbol")
    void remove(@AuthenticationPrincipal Jwt jwt, @PathVariable String ticker) {
        watchlist.remove(userId(jwt), ticker);
    }

    private List<WatchlistEntry> entries(UUID userId) {
        List<WatchlistService.Entry> items = watchlist.list(userId);
        List<String> tickers = items.stream().map(WatchlistService.Entry::ticker).toList();
        Map<String, SymbolSummary> symbols = stocks.summaries(tickers);
        Map<String, StockOverview.PriceChange> prices = stocks.latestChanges(tickers);
        Map<String, StoredScore> scores = signals.latest(tickers);
        return items.stream().map(item -> {
            SymbolSummary symbol = symbols.get(item.ticker());
            StockOverview.PriceChange price = prices.get(item.ticker());
            StoredScore score = scores.get(item.ticker());
            return new WatchlistEntry(item.ticker(), symbol == null ? null : symbol.name(), item.addedAt(),
                    price == null ? null : price.bar().tradeDate(),
                    price == null ? null : price.bar().close(),
                    price == null ? null : price.change(),
                    price == null ? null : price.changePercent(),
                    score == null ? null : score.total(),
                    score == null ? null : score.label());
        }).toList();
    }

    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    record AddRequest(@NotBlank String ticker) {
    }

    /** Price and score fields are null until the symbol's daily bars have been loaded and scored. */
    record WatchlistEntry(
            String ticker,
            String name,
            Instant addedAt,
            LocalDate tradeDate,
            BigDecimal lastClose,
            BigDecimal change,
            BigDecimal changePercent,
            Double score,
            String label) {
    }
}
