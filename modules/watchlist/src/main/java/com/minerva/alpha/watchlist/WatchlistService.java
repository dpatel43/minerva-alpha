package com.minerva.alpha.watchlist;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.minerva.alpha.common.error.NotFoundException;
import com.minerva.alpha.common.error.PlanLimitExceededException;
import com.minerva.alpha.common.event.UserDeletedEvent;
import com.minerva.alpha.common.market.SymbolCatalog;
import com.minerva.alpha.common.market.Tickers;
import com.minerva.alpha.common.plan.EntitlementLookup;

@Service
public class WatchlistService {

    private final WatchlistItemRepository items;
    private final SymbolCatalog symbols;
    private final EntitlementLookup entitlements;
    private final Clock clock;

    WatchlistService(WatchlistItemRepository items, SymbolCatalog symbols, EntitlementLookup entitlements,
            Clock clock) {
        this.items = items;
        this.symbols = symbols;
        this.entitlements = entitlements;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Entry> list(UUID userId) {
        return items.findByUserIdOrderByAddedAtAscTickerAsc(userId).stream()
                .map(i -> new Entry(i.getTicker(), i.getAddedAt()))
                .toList();
    }

    /**
     * Adds a symbol and starts tracking it. Adding one that's already on the list changes nothing.
     *
     * @return true if it was added, false if it was already there
     */
    @Transactional
    public boolean add(UUID userId, String rawTicker) {
        String ticker = Tickers.normalize(rawTicker);
        if (items.existsByUserIdAndTicker(userId, ticker)) {
            return false;
        }
        if (!symbols.exists(ticker)) {
            throw new NotFoundException("Unknown symbol: " + ticker);
        }
        Integer max = entitlements.maxWatchlistSymbols(userId);
        if (max != null && items.countByUserId(userId) >= max) {
            throw new PlanLimitExceededException(
                    "Your plan allows %d watchlist symbols. Remove one or upgrade to add more.".formatted(max));
        }
        items.save(new WatchlistItem(userId, ticker, clock.instant()));
        symbols.track(ticker);
        return true;
    }

    @Transactional
    public void remove(UUID userId, String rawTicker) {
        items.deleteItem(userId, Tickers.normalize(rawTicker));
    }

    /** Account deletion is a soft delete, so the foreign-key cascade doesn't apply. */
    @EventListener
    @Transactional
    public void onUserDeleted(UserDeletedEvent event) {
        items.deleteAllForUser(event.userId());
    }

    public record Entry(String ticker, Instant addedAt) {
    }
}
