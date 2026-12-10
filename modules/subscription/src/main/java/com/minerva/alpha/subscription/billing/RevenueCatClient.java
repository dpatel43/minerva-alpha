package com.minerva.alpha.subscription.billing;

import java.util.UUID;

import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.minerva.alpha.common.error.UpstreamUnavailableException;

/** Reads a customer's entitlements from RevenueCat's REST API (v1, secret API key). */
public class RevenueCatClient {

    private final RestClient rest;

    public RevenueCatClient(RestClient rest) {
        this.rest = rest;
    }

    /**
     * The customer whose App User ID is our user id (the app calls {@code Purchases.logIn(userId)}). RevenueCat
     * creates an empty customer if it has none, so this is only called for users who exist here.
     */
    public CustomerInfo customer(UUID userId) {
        try {
            CustomerInfo info = rest.get().uri("/v1/subscribers/{id}", userId.toString())
                    .retrieve()
                    .body(CustomerInfo.class);
            if (info == null || info.subscriber() == null) {
                throw new UpstreamUnavailableException("RevenueCat returned no customer info");
            }
            return info;
        } catch (RestClientException e) {
            throw new UpstreamUnavailableException("RevenueCat is unavailable: " + e.getMessage(), e);
        }
    }
}
