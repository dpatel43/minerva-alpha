package com.minerva.alpha.subscription.billing;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The parts of RevenueCat's v1 customer info ({@code GET /v1/subscribers/{app_user_id}}) that decide a plan. Dates
 * are ISO 8601; a null {@code expires_date} is a purchase that doesn't expire.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CustomerInfo(Subscriber subscriber) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Subscriber(
            Map<String, Entitlement> entitlements,
            Map<String, Subscription> subscriptions,
            @JsonProperty("non_subscriptions") Map<String, List<Purchase>> nonSubscriptions) {

        public Subscriber {
            entitlements = entitlements == null ? Map.of() : entitlements;
            subscriptions = subscriptions == null ? Map.of() : subscriptions;
            nonSubscriptions = nonSubscriptions == null ? Map.of() : nonSubscriptions;
        }
    }

    /** One entitlement, keyed by its identifier; RevenueCat lists expired ones too. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Entitlement(
            @JsonProperty("expires_date") Instant expiresDate,
            @JsonProperty("grace_period_expires_date") Instant gracePeriodExpiresDate,
            @JsonProperty("product_identifier") String productIdentifier,
            @JsonProperty("purchase_date") Instant purchaseDate) {
    }

    /** A subscription product, keyed by product identifier. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Subscription(@JsonProperty("is_sandbox") boolean sandbox, String store) {
    }

    /** A one-time purchase. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Purchase(@JsonProperty("is_sandbox") boolean sandbox, String store) {
    }
}
