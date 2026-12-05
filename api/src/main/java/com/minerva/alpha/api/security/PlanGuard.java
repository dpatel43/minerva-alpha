package com.minerva.alpha.api.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import com.minerva.alpha.auth.token.AccessTokenService;
import com.minerva.alpha.common.plan.PlanTier;

/**
 * Backs {@link RequiresPlan}: compares the token's {@code plan} claim with the required tier.
 */
@Component("planGuard")
public class PlanGuard {

    public boolean atLeast(Authentication authentication, String requiredPlan) {
        if (!(authentication instanceof JwtAuthenticationToken jwt)) {
            return false;
        }
        String plan = jwt.getToken().getClaimAsString(AccessTokenService.CLAIM_PLAN);
        try {
            return PlanTier.valueOf(plan).includes(PlanTier.valueOf(requiredPlan));
        } catch (IllegalArgumentException | NullPointerException e) {
            return false;
        }
    }
}
