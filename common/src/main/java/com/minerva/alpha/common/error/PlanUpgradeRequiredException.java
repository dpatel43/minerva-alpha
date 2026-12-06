package com.minerva.alpha.common.error;

/**
 * The feature isn't part of the user's plan (e.g. score alerts on Free). Mapped to HTTP 403.
 */
public class PlanUpgradeRequiredException extends RuntimeException {

    public PlanUpgradeRequiredException(String message) {
        super(message);
    }
}
