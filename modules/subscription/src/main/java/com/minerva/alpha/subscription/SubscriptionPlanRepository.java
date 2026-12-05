package com.minerva.alpha.subscription;

import org.springframework.data.jpa.repository.JpaRepository;

import com.minerva.alpha.common.plan.PlanTier;

interface SubscriptionPlanRepository extends JpaRepository<SubscriptionPlan, PlanTier> {
}
