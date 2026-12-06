package com.minerva.alpha.alerts;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.minerva.alpha.common.event.UserDeletedEvent;

/** The alerts that fired for a user, newest first, with read/unread state. */
@Service
public class AlertInboxService {

    public static final int MAX_PAGE = 100;

    private final AlertEventRepository events;
    private final Clock clock;

    AlertInboxService(AlertEventRepository events, Clock clock) {
        this.events = events;
        this.clock = clock;
    }

    /** Up to {@code limit} events triggered before {@code before} (all if null), newest first. */
    @Transactional(readOnly = true)
    public Page list(UUID userId, Instant before, int limit) {
        Limit page = Limit.of(Math.clamp(limit, 1, MAX_PAGE));
        List<AlertEvent> found = before == null
                ? events.findByUserIdOrderByTriggeredAtDescIdDesc(userId, page)
                : events.findByUserIdAndTriggeredAtBeforeOrderByTriggeredAtDescIdDesc(userId, before, page);
        return new Page(found.stream().map(EventView::of).toList(), events.countByUserIdAndReadAtIsNull(userId));
    }

    @Transactional
    public void markRead(UUID userId, UUID eventId) {
        events.markRead(userId, eventId, clock.instant());
    }

    @Transactional
    public void markAllRead(UUID userId) {
        events.markAllRead(userId, clock.instant());
    }

    @EventListener
    @Transactional
    public void onUserDeleted(UserDeletedEvent event) {
        events.deleteAllForUser(event.userId());
    }

    public record Page(List<EventView> events, long unreadCount) {
    }

    public record EventView(
            UUID id,
            UUID alertId,
            String ticker,
            AlertKind kind,
            String title,
            String body,
            Instant triggeredAt,
            boolean read) {

        static EventView of(AlertEvent e) {
            return new EventView(e.getId(), e.getAlertId(), e.getTicker(), e.getKind(), e.getTitle(), e.getBody(),
                    e.getTriggeredAt(), e.getReadAt() != null);
        }
    }
}
