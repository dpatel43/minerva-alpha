package com.stockpilot.subscription;

import org.springframework.data.jpa.repository.JpaRepository;

import com.stockpilot.common.plan.PlanTier;

interface SubscriptionPlanRepository extends JpaRepository<SubscriptionPlan, PlanTier> {
}
