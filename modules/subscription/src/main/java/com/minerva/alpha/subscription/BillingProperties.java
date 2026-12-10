package com.minerva.alpha.subscription;

import java.time.Duration;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import com.minerva.alpha.common.plan.PlanTier;

/**
 * Paid plans, bought in the app stores through RevenueCat ({@code minerva-alpha.billing.*}).
 *
 * @param periodEndTolerance how long a paid plan stays after its period end without a renewal from RevenueCat, so a
 *                           late renewal webhook doesn't drop the user to Free for a moment
 */
@ConfigurationProperties("minerva-alpha.billing")
public record BillingProperties(@DefaultValue("1h") Duration periodEndTolerance, @DefaultValue RevenueCat revenuecat) {

    public BillingProperties {
        if (periodEndTolerance.isNegative()) {
            throw new IllegalArgumentException("minerva-alpha.billing.period-end-tolerance must not be negative");
        }
    }

    /**
     * @param enabled             off: the webhook answers 404 and nothing calls RevenueCat
     * @param baseUrl             RevenueCat's REST API
     * @param apiKey              secret API key (v1) for reading a customer's entitlements
     * @param webhookAuthorization the exact Authorization header value set on the webhook in RevenueCat's dashboard
     * @param entitlements        RevenueCat entitlement identifier → plan; unknown entitlements are ignored
     * @param allowSandbox        count sandbox (TestFlight, test card) purchases; off in production
     * @param timeout             connect and read timeout for RevenueCat calls
     * @param reconcileBatch      most lapsed subscriptions re-checked per reconcile run
     */
    public record RevenueCat(
            boolean enabled,
            @DefaultValue("https://api.revenuecat.com") String baseUrl,
            String apiKey,
            String webhookAuthorization,
            @DefaultValue Map<String, PlanTier> entitlements,
            boolean allowSandbox,
            @DefaultValue("10s") Duration timeout,
            @DefaultValue("100") int reconcileBatch) {

        public RevenueCat {
            entitlements = entitlements == null ? Map.of() : Map.copyOf(entitlements);
            if (enabled) {
                require(apiKey, "api-key (REVENUECAT_API_KEY)");
                require(webhookAuthorization, "webhook-authorization (REVENUECAT_WEBHOOK_AUTHORIZATION)");
                if (entitlements.isEmpty()) {
                    throw new IllegalArgumentException(
                            "minerva-alpha.billing.revenuecat.entitlements must map at least one entitlement");
                }
                if (entitlements.containsValue(PlanTier.FREE)) {
                    throw new IllegalArgumentException(
                            "minerva-alpha.billing.revenuecat.entitlements must map to paid plans, not FREE");
                }
            }
            if (reconcileBatch < 1) {
                throw new IllegalArgumentException("minerva-alpha.billing.revenuecat.reconcile-batch must be at least 1");
            }
        }

        private static void require(String value, String name) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException(
                        "minerva-alpha.billing.revenuecat." + name + " is required when RevenueCat is enabled");
            }
        }
    }
}
