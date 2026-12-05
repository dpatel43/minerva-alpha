package com.minerva.alpha.common.plan;

/**
 * Subscription tiers, ordered from lowest to highest. A higher tier includes everything in the tiers below it.
 */
public enum PlanTier {
    FREE,
    PRO,
    PREMIUM;

    public boolean includes(PlanTier required) {
        return this.ordinal() >= required.ordinal();
    }
}
