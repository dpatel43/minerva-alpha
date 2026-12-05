package com.minerva.alpha.api.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.security.access.prepost.PreAuthorize;

import com.minerva.alpha.common.plan.PlanTier;

/**
 * Restricts an endpoint to users whose plan is at least {@link #value()}. Calls from lower plans get 403.
 *
 * <p>Checks the {@code plan} claim of the access token, so an upgrade or downgrade takes effect at the next token
 * refresh (at most the access-token lifetime).
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@PreAuthorize("@planGuard.atLeast(authentication, '{value}')")
public @interface RequiresPlan {

    PlanTier value();
}
