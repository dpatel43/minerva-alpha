package com.minerva.alpha.subscription;

import java.time.Duration;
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
        /** Account deleted. */
        CANCELED,
        /** The paid period ended; the user went back to Free. */
        EXPIRED,
        /** Superseded by another plan (upgrade, downgrade, a new purchase). */
        REPLACED
    }

    /** {@link #getExternalRef()} of a plan given by hand (database edit), which billing never changes. */
    public static final String MANUAL_GRANT = "manual-grant";

    /** {@link #getExternalRef()} of a plan bought through the app stores and kept in step by RevenueCat. */
    public static final String REVENUECAT = "revenuecat";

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

    /** A store subscription; {@code periodEnd} null means it doesn't expire. */
    static UserSubscription startPaid(UUID userId, PlanTier plan, Instant periodEnd, String externalRef,
            Instant now) {
        UserSubscription s = startFree(userId, now);
        s.plan = plan;
        s.currentPeriodEnd = periodEnd;
        s.externalRef = externalRef;
        return s;
    }

    void cancel(Instant now) {
        end(Status.CANCELED, now);
    }

    void end(Status status, Instant now) {
        this.status = status;
        this.updatedAt = now;
    }

    void extendTo(Instant periodEnd, Instant now) {
        this.currentPeriodEnd = periodEnd;
        this.updatedAt = now;
    }

    /** Whether a paid period is over, allowing {@code tolerance} for a late renewal. Never for Free or lifetime. */
    boolean lapsed(Instant now, Duration tolerance) {
        return currentPeriodEnd != null && currentPeriodEnd.plus(tolerance).isBefore(now);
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
