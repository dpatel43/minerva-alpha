package com.minerva.alpha.alerts;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface AlertRepository extends JpaRepository<Alert, UUID> {

    List<Alert> findByUserIdOrderByCreatedAtAsc(UUID userId);

    Optional<Alert> findByIdAndUserId(UUID id, UUID userId);

    long countByUserIdAndActiveTrue(UUID userId);

    List<Alert> findByTickerAndActiveTrueAndKindIn(String ticker, Collection<AlertKind> kinds);

    /** Tickers with at least one active alert of these kinds, in ticker order. */
    @Query("select distinct a.ticker from Alert a where a.active = true and a.kind in :kinds order by a.ticker")
    List<String> activeTickers(Collection<AlertKind> kinds, Limit limit);

    @Query("""
            select distinct a.ticker from Alert a
            where a.active = true and a.kind in :kinds and a.ticker in :tickers order by a.ticker""")
    List<String> activeTickersAmong(Collection<AlertKind> kinds, Collection<String> tickers);

    /** Switches a one-shot alert off as it fires. 0 if it already fired (or was switched off) meanwhile. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Alert a set a.active = false, a.lastTriggeredAt = :now where a.id = :id and a.active = true")
    int fireOnce(UUID id, Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Alert a set a.lastTriggeredAt = :now where a.id = :id and a.active = true")
    int fireRepeating(UUID id, Instant now);

    @Modifying
    @Query("delete from Alert a where a.userId = :userId")
    int deleteAllForUser(UUID userId);
}
