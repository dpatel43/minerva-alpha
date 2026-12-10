package com.minerva.alpha.subscription.billing;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.minerva.alpha.subscription.BillingProperties;
import com.minerva.alpha.subscription.SubscriptionService;
import com.minerva.alpha.subscription.SubscriptionService.StorePlanOutcome;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * Brings one user's plan in step with RevenueCat: reads the customer's current entitlements (RevenueCat's advice,
 * instead of trusting a webhook's contents, so duplicate, late and out-of-order webhooks do no harm) and applies the
 * resulting plan. Counted as {@code billing_syncs_total{outcome}}.
 */
@Service
public class RevenueCatSync {

    private static final Logger log = LoggerFactory.getLogger(RevenueCatSync.class);

    private final RevenueCatClient client;
    private final SubscriptionService subscriptions;
    private final BillingProperties.RevenueCat properties;
    private final MeterRegistry meters;
    private final Clock clock;

    RevenueCatSync(RevenueCatClient client, SubscriptionService subscriptions, BillingProperties properties,
            MeterRegistry meters, Clock clock) {
        this.client = client;
        this.subscriptions = subscriptions;
        this.properties = properties.revenuecat();
        this.meters = meters;
        this.clock = clock;
    }

    /** Throws {@code UpstreamUnavailableException} when RevenueCat can't be reached. */
    public StorePlanOutcome sync(UUID userId) {
        StorePlanOutcome outcome;
        if (!subscriptions.hasAccount(userId)) {
            // Not ours, or deleted: don't call RevenueCat, which would create an empty customer
            outcome = StorePlanOutcome.NO_ACCOUNT;
        } else {
            CustomerInfo info = client.customer(userId);
            PlanResolver.Resolved resolved = PlanResolver.resolve(info.subscriber(), properties.entitlements(),
                    properties.allowSandbox(), clock.instant());
            outcome = subscriptions.applyStorePlan(userId, resolved.plan(), resolved.periodEnd());
            if (outcome == StorePlanOutcome.CHANGED) {
                log.info("Plan of user {} is now {} until {}", userId, resolved.plan(),
                        resolved.periodEnd() == null ? "no end" : resolved.periodEnd());
            } else if (outcome == StorePlanOutcome.MANUAL_KEPT) {
                log.info("User {} has a plan given by hand; RevenueCat says {}, left unchanged", userId,
                        resolved.plan());
            }
        }
        meters.counter("billing.syncs", "outcome", outcome.name().toLowerCase()).increment();
        return outcome;
    }

    /**
     * Safety net for missed webhooks: re-checks the store subscriptions whose period has ended (oldest first, at
     * most {@code reconcile-batch}), so a renewal extends them and an expiry returns them to Free. Returns how many
     * were checked; one failure doesn't stop the others.
     */
    public int reconcileLapsed() {
        List<UUID> lapsed = subscriptions.lapsedStoreSubscribers(properties.reconcileBatch());
        int failed = 0;
        for (UUID userId : lapsed) {
            try {
                sync(userId);
            } catch (RuntimeException e) {
                failed++;
                log.warn("Couldn't re-check user {} with RevenueCat: {}", userId, e.getMessage());
            }
        }
        if (!lapsed.isEmpty()) {
            log.info("Re-checked {} lapsed store subscription(s) with RevenueCat, {} failed", lapsed.size(), failed);
        }
        return lapsed.size();
    }
}
