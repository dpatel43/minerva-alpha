package com.minerva.alpha.subscription.billing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.minerva.alpha.subscription.BillingProperties;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * RevenueCat's webhook. Every event is only a sign that a customer changed: each of our users it names is synced
 * from RevenueCat's API ({@link RevenueCatSync}). Counted as {@code billing_webhooks_total{result}}.
 */
@Service
public class RevenueCatWebhooks {

    private static final Logger log = LoggerFactory.getLogger(RevenueCatWebhooks.class);

    /** More user ids than this in one event is not a real event. */
    private static final int MAX_USERS = 10;

    public enum Result {
        /** Billing is off: answer 404. */
        DISABLED,
        /** Wrong or missing Authorization header: answer 401. */
        UNAUTHORIZED,
        /** Done (or nothing to do): answer 200. */
        OK
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Envelope(@JsonProperty("api_version") String apiVersion, Event event) {
    }

    /** The fields used from an event; RevenueCat adds fields and types without notice. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Event(
            String id,
            String type,
            String environment,
            @JsonProperty("app_user_id") String appUserId,
            @JsonProperty("original_app_user_id") String originalAppUserId,
            List<String> aliases,
            @JsonProperty("transferred_from") List<String> transferredFrom,
            @JsonProperty("transferred_to") List<String> transferredTo) {
    }

    private final BillingProperties.RevenueCat properties;
    private final RevenueCatSync sync;
    private final MeterRegistry meters;

    RevenueCatWebhooks(BillingProperties properties, RevenueCatSync sync, MeterRegistry meters) {
        this.properties = properties.revenuecat();
        this.sync = sync;
        this.meters = meters;
    }

    /**
     * Throws {@code UpstreamUnavailableException} if RevenueCat can't be reached, so the webhook answers 503 and
     * RevenueCat retries (up to 5 times over about 80 minutes).
     */
    public Result handle(String authorization, Envelope envelope) {
        if (!properties.enabled()) {
            return Result.DISABLED;
        }
        if (!authorized(authorization)) {
            count("unauthorized");
            return Result.UNAUTHORIZED;
        }
        Event event = envelope == null ? null : envelope.event();
        if (event == null || event.type() == null) {
            count("ignored");
            return Result.OK;
        }
        if ("TEST".equals(event.type())) {
            log.info("RevenueCat test webhook {} received", event.id());
            count("test");
            return Result.OK;
        }
        Set<UUID> users = ourUsers(event);
        log.info("RevenueCat {} {} ({}) for {} user(s)", event.type(), event.id(), event.environment(), users.size());
        try {
            users.forEach(sync::sync);
        } catch (RuntimeException e) {
            count("failed");
            throw e;
        }
        count(users.isEmpty() ? "ignored" : "synced");
        return Result.OK;
    }

    private boolean authorized(String authorization) {
        if (authorization == null) {
            return false;
        }
        return MessageDigest.isEqual(authorization.getBytes(StandardCharsets.UTF_8),
                properties.webhookAuthorization().getBytes(StandardCharsets.UTF_8));
    }

    /** Every id in the event that is one of our user ids; anonymous ids ($RCAnonymousID:...) are skipped. */
    private static Set<UUID> ourUsers(Event event) {
        Set<UUID> users = new LinkedHashSet<>();
        Stream.of(Stream.of(event.appUserId(), event.originalAppUserId()), stream(event.aliases()),
                        stream(event.transferredFrom()), stream(event.transferredTo()))
                .flatMap(s -> s)
                .map(RevenueCatWebhooks::uuid)
                .filter(Objects::nonNull)
                .limit(MAX_USERS)
                .forEach(users::add);
        return users;
    }

    private static Stream<String> stream(List<String> ids) {
        return ids == null ? Stream.empty() : ids.stream();
    }

    private static UUID uuid(String id) {
        if (id == null || id.length() != 36) {
            return null;
        }
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void count(String result) {
        meters.counter("billing.webhooks", "result", result).increment();
    }
}
