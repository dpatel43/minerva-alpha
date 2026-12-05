package com.minerva.alpha.watchlist;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface WatchlistItemRepository extends JpaRepository<WatchlistItem, UUID> {

    List<WatchlistItem> findByUserIdOrderByAddedAtAscTickerAsc(UUID userId);

    long countByUserId(UUID userId);

    boolean existsByUserIdAndTicker(UUID userId, String ticker);

    @Modifying
    @Query("delete from WatchlistItem i where i.userId = :userId and i.ticker = :ticker")
    int deleteItem(UUID userId, String ticker);

    @Modifying
    @Query("delete from WatchlistItem i where i.userId = :userId")
    int deleteAllForUser(UUID userId);
}
