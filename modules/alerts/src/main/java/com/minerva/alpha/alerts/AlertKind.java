package com.minerva.alpha.alerts;

import com.minerva.alpha.common.plan.PlanTier;

/** What an alert watches. Price alerts work on every plan; score alerts need Pro. */
public enum AlertKind {
    /** The price reaches the threshold or more. Fires once, then switches off. */
    PRICE_ABOVE,
    /** The price falls to the threshold or less. Fires once, then switches off. */
    PRICE_BELOW,
    /** The opportunity score (0 to 100) reaches the threshold or more. Fires once, then switches off. */
    SCORE_ABOVE,
    /** The opportunity score falls to the threshold or less. Fires once, then switches off. */
    SCORE_BELOW,
    /** The score's setup label changes (e.g. NEUTRAL to BULLISH). No threshold; stays on and fires each time. */
    LABEL_CHANGE;

    public boolean isPrice() {
        return this == PRICE_ABOVE || this == PRICE_BELOW;
    }

    public boolean isScore() {
        return !isPrice();
    }

    /** Repeating alerts stay on after they fire. */
    public boolean repeats() {
        return this == LABEL_CHANGE;
    }

    public boolean needsThreshold() {
        return this != LABEL_CHANGE;
    }

    public PlanTier minimumPlan() {
        return isPrice() ? PlanTier.FREE : PlanTier.PRO;
    }
}
