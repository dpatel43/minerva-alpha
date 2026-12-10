package com.minerva.alpha.subscription;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.minerva.alpha.common.event.UserDeletedEvent;
import com.minerva.alpha.common.event.UserRegisteredEvent;
import com.minerva.alpha.common.plan.EntitlementLookup;
import com.minerva.alpha.common.plan.PlanTier;
import com.minerva.alpha.common.plan.UserPlanLookup;

@Service
public class SubscriptionService implements UserPlanLookup, EntitlementLookup {

    private final UserSubscriptionRepository subscriptions;
    private final SubscriptionPlanRepository plans;
    private final BillingProperties billing;
    private final Clock clock;

    SubscriptionService(UserSubscriptionRepository subscriptions, SubscriptionPlanRepository plans,
            BillingProperties billing, Clock clock) {
        this.subscriptions = subscriptions;
        this.plans = plans;
        this.billing = billing;
        this.clock = clock;
    }

    /** The active plan; a paid plan whose period ended (beyond the tolerance) counts as Free. */
    @Override
    @Transactional(readOnly = true)
    public PlanTier currentPlan(UUID userId) {
        return subscriptions.findByUserIdAndStatus(userId, UserSubscription.Status.ACTIVE)
                .filter(s -> !s.lapsed(clock.instant(), billing.periodEndTolerance()))
                .map(UserSubscription::getPlan)
                .orElse(PlanTier.FREE);
    }

    /** Whether the user has an account (deleted accounts have no active subscription row). */
    @Transactional(readOnly = true)
    public boolean hasAccount(UUID userId) {
        return subscriptions.findByUserIdAndStatus(userId, UserSubscription.Status.ACTIVE).isPresent();
    }

    /** What {@link #applyStorePlan} did. */
    public enum StorePlanOutcome {
        UNCHANGED,
        CHANGED,
        /** The user's plan was given by hand ({@link UserSubscription#MANUAL_GRANT}) and is left alone. */
        MANUAL_KEPT,
        NO_ACCOUNT
    }

    /**
     * Sets the plan the app stores say the user has: {@code plan} until {@code periodEnd} (null: no end), or Free.
     * The previous row is kept as history (REPLACED, or EXPIRED when going back to Free).
     */
    @Transactional
    public StorePlanOutcome applyStorePlan(UUID userId, PlanTier plan, Instant periodEnd) {
        Instant now = clock.instant();
        UserSubscription active = subscriptions.findByUserIdAndStatus(userId, UserSubscription.Status.ACTIVE)
                .orElse(null);
        if (active == null) {
            return StorePlanOutcome.NO_ACCOUNT;
        }
        if (UserSubscription.MANUAL_GRANT.equals(active.getExternalRef())) {
            return StorePlanOutcome.MANUAL_KEPT;
        }
        if (plan == PlanTier.FREE) {
            if (active.getPlan() == PlanTier.FREE) {
                return StorePlanOutcome.UNCHANGED;
            }
            replace(active, UserSubscription.Status.EXPIRED, UserSubscription.startFree(userId, now), now);
            return StorePlanOutcome.CHANGED;
        }
        if (active.getPlan() == plan && UserSubscription.REVENUECAT.equals(active.getExternalRef())) {
            if (Objects.equals(active.getCurrentPeriodEnd(), periodEnd)) {
                return StorePlanOutcome.UNCHANGED;
            }
            active.extendTo(periodEnd, now);
            return StorePlanOutcome.CHANGED;
        }
        replace(active, UserSubscription.Status.REPLACED,
                UserSubscription.startPaid(userId, plan, periodEnd, UserSubscription.REVENUECAT, now), now);
        return StorePlanOutcome.CHANGED;
    }

    /** Store subscriptions whose period has ended, oldest first, at most {@code limit}. */
    @Transactional(readOnly = true)
    public List<UUID> lapsedStoreSubscribers(int limit) {
        return subscriptions.findByStatusAndExternalRefAndCurrentPeriodEndBeforeOrderByCurrentPeriodEndAsc(
                        UserSubscription.Status.ACTIVE, UserSubscription.REVENUECAT, clock.instant(), Limit.of(limit))
                .stream()
                .map(UserSubscription::getUserId)
                .toList();
    }

    private void replace(UserSubscription active, UserSubscription.Status endedAs, UserSubscription next,
            Instant now) {
        active.end(endedAs, now);
        // One ACTIVE row per user (unique index): end the old one before inserting the new one
        subscriptions.saveAndFlush(active);
        subscriptions.save(next);
    }

    @Transactional(readOnly = true)
    public Entitlements entitlementsFor(UUID userId) {
        PlanTier tier = currentPlan(userId);
        SubscriptionPlan plan = plans.findById(tier)
                .orElseThrow(() -> new IllegalStateException("Plan catalog is missing " + tier));
        return new Entitlements(
                plan.getCode(),
                plan.getDisplayName(),
                plan.getMaxWatchlistSymbols(),
                plan.getMaxDailyAiAnalyses(),
                plan.getMaxActiveAlerts(),
                plan.getFeatures());
    }

    @Override
    @Transactional(readOnly = true)
    public Integer maxWatchlistSymbols(UUID userId) {
        return entitlementsFor(userId).maxWatchlistSymbols();
    }

    @Override
    @Transactional(readOnly = true)
    public Integer maxActiveAlerts(UUID userId) {
        return entitlementsFor(userId).maxActiveAlerts();
    }

    @Override
    @Transactional(readOnly = true)
    public Integer maxDailyAiAnalyses(UUID userId) {
        return entitlementsFor(userId).maxDailyAiAnalyses();
    }

    /** New accounts start on the free plan. Runs inside the registration transaction. */
    @EventListener
    @Transactional
    public void onUserRegistered(UserRegisteredEvent event) {
        subscriptions.save(UserSubscription.startFree(event.userId(), clock.instant()));
    }

    @EventListener
    @Transactional
    public void onUserDeleted(UserDeletedEvent event) {
        subscriptions.findByUserIdAndStatus(event.userId(), UserSubscription.Status.ACTIVE)
                .ifPresent(s -> s.cancel(clock.instant()));
    }
}
