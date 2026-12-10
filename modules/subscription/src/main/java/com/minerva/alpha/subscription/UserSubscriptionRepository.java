package com.minerva.alpha.subscription;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

interface UserSubscriptionRepository extends JpaRepository<UserSubscription, UUID> {

    Optional<UserSubscription> findByUserIdAndStatus(UUID userId, UserSubscription.Status status);

    /** Paid periods that have ended, oldest first; index {@code ix_user_subscriptions_status_period_end}. */
    List<UserSubscription> findByStatusAndExternalRefAndCurrentPeriodEndBeforeOrderByCurrentPeriodEndAsc(
            UserSubscription.Status status, String externalRef, Instant before, Limit limit);
}
