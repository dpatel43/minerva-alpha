package com.stockpilot.subscription;

import java.util.Set;

import com.stockpilot.common.plan.PlanTier;

/**
 * What a user's current plan allows. Limits are null when unlimited.
 */
public record Entitlements(
        PlanTier plan,
        String planName,
        Integer maxWatchlistSymbols,
        Integer maxDailyAiAnalyses,
        Set<String> features) {

    public boolean hasFeature(String feature) {
        return features.contains(feature);
    }
}
