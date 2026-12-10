package com.minerva.alpha.subscription.billing;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.minerva.alpha.common.plan.PlanTier;

/** Works out the plan a RevenueCat customer has now. Pure, so it is unit-tested on its own. */
public final class PlanResolver {

    /** {@code plan} until {@code periodEnd}; null period end: no end (lifetime, or Free). */
    public record Resolved(PlanTier plan, Instant periodEnd) {

        static final Resolved FREE = new Resolved(PlanTier.FREE, null);
    }

    private PlanResolver() {
    }

    /**
     * The highest plan among the customer's entitlements that still give access (not expired, or in a billing grace
     * period), counting only entitlements in {@code plans} and, unless {@code allowSandbox}, only real purchases.
     * The period end is the latest of that plan's expiry and grace end.
     */
    public static Resolved resolve(CustomerInfo.Subscriber subscriber, Map<String, PlanTier> plans,
            boolean allowSandbox, Instant now) {
        Resolved best = Resolved.FREE;
        for (Map.Entry<String, CustomerInfo.Entitlement> entry : subscriber.entitlements().entrySet()) {
            PlanTier plan = plans.get(entry.getKey());
            CustomerInfo.Entitlement e = entry.getValue();
            if (plan == null || e == null || (!allowSandbox && sandbox(subscriber, e.productIdentifier()))) {
                continue;
            }
            boolean lifetime = e.expiresDate() == null;
            Instant end = lifetime ? null : later(e.expiresDate(), e.gracePeriodExpiresDate());
            if (!lifetime && !end.isAfter(now)) {
                continue;
            }
            if (plan.ordinal() > best.plan().ordinal()
                    || (plan == best.plan() && best.periodEnd() != null && (end == null || end.isAfter(best.periodEnd())))) {
                best = new Resolved(plan, end);
            }
        }
        return best;
    }

    private static boolean sandbox(CustomerInfo.Subscriber subscriber, String product) {
        CustomerInfo.Subscription subscription = subscriber.subscriptions().get(product);
        if (subscription != null) {
            return subscription.sandbox();
        }
        List<CustomerInfo.Purchase> purchases = subscriber.nonSubscriptions().get(product);
        return purchases != null && !purchases.isEmpty() && purchases.stream().allMatch(CustomerInfo.Purchase::sandbox);
    }

    private static Instant later(Instant a, Instant b) {
        return b != null && b.isAfter(a) ? b : a;
    }
}
