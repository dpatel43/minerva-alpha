package com.minerva.alpha.common.error;

/**
 * The user's plan doesn't allow more of something (e.g. watchlist symbols). Mapped to HTTP 409.
 */
public class PlanLimitExceededException extends RuntimeException {

    public PlanLimitExceededException(String message) {
        super(message);
    }
}
