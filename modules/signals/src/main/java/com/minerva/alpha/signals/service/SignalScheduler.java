package com.minerva.alpha.signals.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/** Safety net: rescores every tracked symbol each weekday evening, in case an event was missed. */
@Component
@ConditionalOnBooleanProperty(name = "minerva-alpha.signals.scheduling.enabled", matchIfMissing = true)
class SignalScheduler {

    private final SignalService signals;

    SignalScheduler(SignalService signals) {
        this.signals = signals;
    }

    @Scheduled(cron = "${minerva-alpha.signals.scheduling.recalculate-cron:0 0 19 * * MON-FRI}",
            zone = "${minerva-alpha.signals.market-zone:America/New_York}")
    @SchedulerLock(name = "signals-recalculate")
    void recalculate() {
        signals.recalculateTracked();
    }
}
