package com.minerva.alpha.subscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.minerva.alpha.common.plan.PlanTier;

class BillingPropertiesTest {

    private static BillingProperties.RevenueCat revenueCat(boolean enabled, String apiKey, String secret,
            Map<String, PlanTier> plans) {
        return new BillingProperties.RevenueCat(enabled, "https://api.revenuecat.com", apiKey, secret, plans, false,
                Duration.ofSeconds(10), 100);
    }

    @Test
    void offNeedsNoKeys() {
        assertThat(revenueCat(false, null, null, null).entitlements()).isEmpty();
    }

    @Test
    void onNeedsKeysAndPaidPlans() {
        Map<String, PlanTier> plans = Map.of("pro", PlanTier.PRO);
        assertThatThrownBy(() -> revenueCat(true, "", "secret", plans))
                .hasMessageContaining("api-key (REVENUECAT_API_KEY)");
        assertThatThrownBy(() -> revenueCat(true, "key", null, plans))
                .hasMessageContaining("webhook-authorization (REVENUECAT_WEBHOOK_AUTHORIZATION)");
        assertThatThrownBy(() -> revenueCat(true, "key", "secret", Map.of()))
                .hasMessageContaining("at least one entitlement");
        assertThatThrownBy(() -> revenueCat(true, "key", "secret", Map.of("free", PlanTier.FREE)))
                .hasMessageContaining("not FREE");
        assertThat(revenueCat(true, "key", "secret", plans).entitlements()).containsEntry("pro", PlanTier.PRO);
    }
}
