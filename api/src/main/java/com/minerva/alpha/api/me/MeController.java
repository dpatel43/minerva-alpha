package com.minerva.alpha.api.me;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.minerva.alpha.auth.AccountService;
import com.minerva.alpha.auth.identity.IdentityProvider;
import com.minerva.alpha.subscription.Entitlements;
import com.minerva.alpha.subscription.SubscriptionService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/me")
@Tag(name = "Account")
@SecurityRequirement(name = "bearer")
class MeController {

    private final AccountService accounts;
    private final SubscriptionService subscriptions;

    MeController(AccountService accounts, SubscriptionService subscriptions) {
        this.accounts = accounts;
        this.subscriptions = subscriptions;
    }

    @GetMapping
    @Operation(summary = "Current user's profile, linked sign-in providers and plan entitlements")
    MeResponse me(@AuthenticationPrincipal Jwt jwt) {
        UUID userId = UUID.fromString(jwt.getSubject());
        AccountService.UserProfile profile = accounts.profile(userId);
        return new MeResponse(profile.id(), profile.email(), profile.displayName(), profile.providers(),
                profile.createdAt(), subscriptions.entitlementsFor(userId));
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete the current user's account")
    void delete(@AuthenticationPrincipal Jwt jwt) {
        accounts.delete(UUID.fromString(jwt.getSubject()));
    }

    record MeResponse(
            UUID id,
            String email,
            String displayName,
            List<IdentityProvider> providers,
            Instant createdAt,
            Entitlements plan) {
    }
}
