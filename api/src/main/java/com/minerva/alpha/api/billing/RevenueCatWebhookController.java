package com.minerva.alpha.api.billing;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.minerva.alpha.subscription.billing.RevenueCatWebhooks;

import io.swagger.v3.oas.annotations.Hidden;

/**
 * Called by RevenueCat when a customer's purchases change. Authenticated by the shared Authorization header set in
 * RevenueCat's dashboard, not by a user token. 503 when RevenueCat's API can't be reached makes RevenueCat retry.
 */
@Hidden
@RestController
public class RevenueCatWebhookController {

    public static final String PATH = "/api/v1/billing/revenuecat/webhook";

    private final RevenueCatWebhooks webhooks;

    RevenueCatWebhookController(RevenueCatWebhooks webhooks) {
        this.webhooks = webhooks;
    }

    @PostMapping(PATH)
    ResponseEntity<Void> receive(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody(required = false) RevenueCatWebhooks.Envelope body) {
        HttpStatus status = switch (webhooks.handle(authorization, body)) {
            case DISABLED -> HttpStatus.NOT_FOUND;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case OK -> HttpStatus.OK;
        };
        return ResponseEntity.status(status).build();
    }
}
