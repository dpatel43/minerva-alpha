package com.minerva.alpha.alerts;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** An alert that fired: an inbox entry, and the outbox row for its push notification. */
@Entity
@Table(name = "alert_events")
public class AlertEvent {

    public enum PushStatus {
        PENDING,
        SENT,
        /** The user has no registered phone. */
        NO_DEVICES,
        /** Expo refused every message, or the send kept failing. */
        FAILED,
        /** Still unsent when it was too old to be worth a notification. */
        EXPIRED
    }

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "alert_id")
    private UUID alertId;

    @Column(name = "dedupe_key", length = 64)
    private String dedupeKey;

    @Column(name = "ticker", nullable = false, length = 16)
    private String ticker;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20)
    private AlertKind kind;

    @Column(name = "title", nullable = false, length = 120)
    private String title;

    @Column(name = "body", nullable = false, length = 500)
    private String body;

    @Column(name = "triggered_at", nullable = false)
    private Instant triggeredAt;

    @Column(name = "read_at")
    private Instant readAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "push_status", nullable = false, length = 16)
    private PushStatus pushStatus;

    @Column(name = "push_attempts", nullable = false)
    private int pushAttempts;

    protected AlertEvent() {
    }

    AlertEvent(Alert alert, String dedupeKey, String title, String body, Instant now) {
        this.id = UUID.randomUUID();
        this.userId = alert.getUserId();
        this.alertId = alert.getId();
        this.dedupeKey = dedupeKey;
        this.ticker = alert.getTicker();
        this.kind = alert.getKind();
        this.title = title;
        this.body = body;
        this.triggeredAt = now;
        this.pushStatus = PushStatus.PENDING;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getAlertId() {
        return alertId;
    }

    public String getTicker() {
        return ticker;
    }

    public AlertKind getKind() {
        return kind;
    }

    public String getTitle() {
        return title;
    }

    public String getBody() {
        return body;
    }

    public Instant getTriggeredAt() {
        return triggeredAt;
    }

    public Instant getReadAt() {
        return readAt;
    }

    public PushStatus getPushStatus() {
        return pushStatus;
    }

    public int getPushAttempts() {
        return pushAttempts;
    }
}
