package com.minerva.alpha.subscription;

import java.time.Instant;
import java.util.UUID;

import com.minerva.alpha.common.plan.PlanTier;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "user_subscriptions")
public class UserSubscription {

    public enum Status {
        ACTIVE,
        CANCELED,
        EXPIRED
    }

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "plan_code", nullable = false)
    private PlanTier plan;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "current_period_end")
    private Instant currentPeriodEnd;

    @Column(name = "external_ref")
    private String externalRef;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected UserSubscription() {
    }

    static UserSubscription startFree(UUID userId, Instant now) {
        UserSubscription s = new UserSubscription();
        s.id = UUID.randomUUID();
        s.userId = userId;
        s.plan = PlanTier.FREE;
        s.status = Status.ACTIVE;
        s.startedAt = now;
        s.createdAt = now;
        s.updatedAt = now;
        return s;
    }

    void cancel(Instant now) {
        this.status = Status.CANCELED;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public PlanTier getPlan() {
        return plan;
    }

    public Status getStatus() {
        return status;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getCurrentPeriodEnd() {
        return currentPeriodEnd;
    }

    public String getExternalRef() {
        return externalRef;
    }
}
