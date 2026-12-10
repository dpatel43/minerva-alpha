package com.minerva.alpha.subscription.billing;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.minerva.alpha.common.plan.PlanTier;
import com.minerva.alpha.subscription.billing.CustomerInfo.Entitlement;
import com.minerva.alpha.subscription.billing.CustomerInfo.Purchase;
import com.minerva.alpha.subscription.billing.CustomerInfo.Subscriber;
import com.minerva.alpha.subscription.billing.CustomerInfo.Subscription;
import com.minerva.alpha.subscription.billing.PlanResolver.Resolved;

class PlanResolverTest {

    private static final Instant NOW = Instant.parse("2026-12-09T12:00:00Z");
    private static final Map<String, PlanTier> PLANS = Map.of("pro", PlanTier.PRO, "premium", PlanTier.PREMIUM);

    private static Entitlement entitlement(String product, Instant expires, Instant graceEnds) {
        return new Entitlement(expires, graceEnds, product, NOW.minus(Duration.ofDays(30)));
    }

    private static Subscriber subscriber(Map<String, Entitlement> entitlements, boolean sandbox) {
        Map<String, Subscription> subscriptions = new HashMap<>();
        entitlements.values().forEach(e -> subscriptions.put(e.productIdentifier(), new Subscription(sandbox, "app_store")));
        return new Subscriber(entitlements, subscriptions, Map.of());
    }

    private static Resolved resolve(Subscriber s) {
        return PlanResolver.resolve(s, PLANS, false, NOW);
    }

    @Test
    void anActiveEntitlementGivesItsPlanUntilItExpires() {
        Instant end = NOW.plus(Duration.ofDays(20));
        assertThat(resolve(subscriber(Map.of("pro", entitlement("pro_monthly", end, null)), false)))
                .isEqualTo(new Resolved(PlanTier.PRO, end));
    }

    @Test
    void anExpiredEntitlementOrNoneMeansFree() {
        assertThat(resolve(subscriber(Map.of("pro", entitlement("pro_monthly", NOW.minusSeconds(1), null)), false)))
                .isEqualTo(new Resolved(PlanTier.FREE, null));
        assertThat(resolve(new Subscriber(null, null, null))).isEqualTo(new Resolved(PlanTier.FREE, null));
    }

    @Test
    void aBillingGracePeriodKeepsThePlanUntilItEnds() {
        Instant graceEnds = NOW.plus(Duration.ofDays(3));
        assertThat(resolve(subscriber(Map.of("pro", entitlement("pro_monthly", NOW.minusSeconds(60), graceEnds)), false)))
                .isEqualTo(new Resolved(PlanTier.PRO, graceEnds));
    }

    @Test
    void aPurchaseWithoutExpiryHasNoPeriodEnd() {
        Subscriber lifetime = new Subscriber(Map.of("premium", entitlement("premium_lifetime", null, null)), Map.of(),
                Map.of("premium_lifetime", List.of(new Purchase(false, "app_store"))));
        assertThat(resolve(lifetime)).isEqualTo(new Resolved(PlanTier.PREMIUM, null));
    }

    @Test
    void theHighestPlanWins() {
        Instant proEnd = NOW.plus(Duration.ofDays(300));
        Instant premiumEnd = NOW.plus(Duration.ofDays(10));
        assertThat(resolve(subscriber(Map.of(
                        "pro", entitlement("pro_yearly", proEnd, null),
                        "premium", entitlement("premium_monthly", premiumEnd, null)), false)))
                .isEqualTo(new Resolved(PlanTier.PREMIUM, premiumEnd));
    }

    @Test
    void entitlementsWithoutAPlanAreIgnored() {
        assertThat(resolve(subscriber(Map.of("beta_badge", entitlement("badge", NOW.plus(Duration.ofDays(5)), null)),
                false)).plan()).isEqualTo(PlanTier.FREE);
    }

    @Test
    void sandboxPurchasesCountOnlyWhenAllowed() {
        Instant end = NOW.plus(Duration.ofDays(1));
        Subscriber sandbox = subscriber(Map.of("pro", entitlement("pro_monthly", end, null)), true);
        assertThat(resolve(sandbox).plan()).isEqualTo(PlanTier.FREE);
        assertThat(PlanResolver.resolve(sandbox, PLANS, true, NOW)).isEqualTo(new Resolved(PlanTier.PRO, end));
    }
}
