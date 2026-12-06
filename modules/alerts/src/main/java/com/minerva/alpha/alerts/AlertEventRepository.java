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

interface AlertEventRepository extends JpaRepository<AlertEvent, UUID> {

    List<AlertEvent> findByUserIdOrderByTriggeredAtDescIdDesc(UUID userId, Limit limit);

    List<AlertEvent> findByUserIdAndTriggeredAtBeforeOrderByTriggeredAtDescIdDesc(UUID userId, Instant before,
            Limit limit);

    long countByUserIdAndReadAtIsNull(UUID userId);

    boolean existsByAlertIdAndDedupeKey(UUID alertId, String dedupeKey);

    List<AlertEvent> findByPushStatusOrderByTriggeredAtAsc(AlertEvent.PushStatus status, Limit limit);

    /** The oldest event in a push state (index ix_alert_events_push), for the backlog gauge. */
    Optional<AlertEvent> findFirstByPushStatusOrderByTriggeredAtAsc(AlertEvent.PushStatus status);

    @Modifying
    @Query("update AlertEvent e set e.readAt = :now where e.userId = :userId and e.id = :id and e.readAt is null")
    int markRead(UUID userId, UUID id, Instant now);

    @Modifying
    @Query("update AlertEvent e set e.readAt = :now where e.userId = :userId and e.readAt is null")
    int markAllRead(UUID userId, Instant now);

    @Modifying
    @Query("""
            update AlertEvent e set e.pushStatus = :status, e.pushAttempts = e.pushAttempts + 1
            where e.id in :ids""")
    int recordPush(Collection<UUID> ids, AlertEvent.PushStatus status);

    @Modifying
    @Query("update AlertEvent e set e.pushStatus = :status where e.id in :ids")
    int setPushStatus(Collection<UUID> ids, AlertEvent.PushStatus status);

    @Modifying
    @Query("delete from AlertEvent e where e.userId = :userId")
    int deleteAllForUser(UUID userId);
}
