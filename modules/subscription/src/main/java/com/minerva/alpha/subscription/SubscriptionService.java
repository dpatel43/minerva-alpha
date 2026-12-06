package com.minerva.alpha.subscription;

import java.time.Clock;
import java.util.UUID;

import org.springframework.context.event.EventListener;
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
    private final Clock clock;

    SubscriptionService(UserSubscriptionRepository subscriptions, SubscriptionPlanRepository plans, Clock clock) {
        this.subscriptions = subscriptions;
        this.plans = plans;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public PlanTier currentPlan(UUID userId) {
        return subscriptions.findByUserIdAndStatus(userId, UserSubscription.Status.ACTIVE)
                .map(UserSubscription::getPlan)
                .orElse(PlanTier.FREE);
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
