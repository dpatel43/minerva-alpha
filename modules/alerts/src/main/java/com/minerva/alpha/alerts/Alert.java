package com.minerva.alpha.alerts;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "alerts")
public class Alert {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "ticker", nullable = false, length = 16)
    private String ticker;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20)
    private AlertKind kind;

    @Column(name = "threshold", precision = 19, scale = 6)
    private BigDecimal threshold;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** When the alert was created or last switched on. Prices from before this don't trigger it. */
    @Column(name = "armed_at", nullable = false)
    private Instant armedAt;

    @Column(name = "last_triggered_at")
    private Instant lastTriggeredAt;

    protected Alert() {
    }

    Alert(UUID userId, String ticker, AlertKind kind, BigDecimal threshold, Instant now) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.ticker = ticker;
        this.kind = kind;
        this.threshold = threshold;
        this.active = true;
        this.createdAt = now;
        this.armedAt = now;
    }

    void arm(Instant now) {
        this.active = true;
        this.armedAt = now;
    }

    void disarm() {
        this.active = false;
    }

    void changeThreshold(BigDecimal threshold) {
        this.threshold = threshold;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getTicker() {
        return ticker;
    }

    public AlertKind getKind() {
        return kind;
    }

    public BigDecimal getThreshold() {
        return threshold;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getArmedAt() {
        return armedAt;
    }

    public Instant getLastTriggeredAt() {
        return lastTriggeredAt;
    }
}
