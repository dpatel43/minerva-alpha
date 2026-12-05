package com.minerva.alpha.common.plan;

import java.util.UUID;

/**
 * Lets modules ask for a user's current plan without depending on the subscription module directly.
 */
public interface UserPlanLookup {

    PlanTier currentPlan(UUID userId);
}
