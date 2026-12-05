package com.minerva.alpha.watchlist;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "watchlist_items")
public class WatchlistItem {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "ticker", nullable = false, length = 16)
    private String ticker;

    @Column(name = "added_at", nullable = false)
    private Instant addedAt;

    protected WatchlistItem() {
    }

    WatchlistItem(UUID userId, String ticker, Instant addedAt) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.ticker = ticker;
        this.addedAt = addedAt;
    }

    public String getTicker() {
        return ticker;
    }

    public Instant getAddedAt() {
        return addedAt;
    }
}
