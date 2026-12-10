package com.minerva.alpha.subscription.billing;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Runs {@link RevenueCatSync#reconcileLapsed()} every hour on one instance. Only when RevenueCat is enabled; off in
 * tests ({@code minerva-alpha.billing.scheduling.enabled=false}), which call it directly.
 */
@Component
@ConditionalOnBooleanProperty(name = "minerva-alpha.billing.revenuecat.enabled")
@ConditionalOnBooleanProperty(name = "minerva-alpha.billing.scheduling.enabled", matchIfMissing = true)
class RevenueCatReconciler {

    private final RevenueCatSync sync;

    RevenueCatReconciler(RevenueCatSync sync) {
        this.sync = sync;
    }

    @Scheduled(cron = "${minerva-alpha.billing.scheduling.reconcile-cron:0 7 * * * *}")
    @SchedulerLock(name = "billing-reconcile", lockAtMostFor = "PT30M")
    void reconcile() {
        sync.reconcileLapsed();
    }
}
