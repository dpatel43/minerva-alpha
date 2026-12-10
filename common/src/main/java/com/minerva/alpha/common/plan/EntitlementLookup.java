package com.minerva.alpha.common.plan;

import java.util.UUID;

/**
 * Lets modules ask for a user's plan limits without depending on the subscription module directly.
 */
public interface EntitlementLookup {

    /** Maximum watchlist symbols for the user's current plan, or {@code null} when unlimited. */
    Integer maxWatchlistSymbols(UUID userId);

    /** Maximum active alerts for the user's current plan, or {@code null} when unlimited. */
    Integer maxActiveAlerts(UUID userId);

    /** AI stock analyses the user's current plan allows a day, or {@code null} when unlimited. */
    Integer maxDailyAiAnalyses(UUID userId);
}
