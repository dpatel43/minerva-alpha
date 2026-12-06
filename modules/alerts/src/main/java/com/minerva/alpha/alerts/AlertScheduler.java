package com.minerva.alpha.alerts;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZonedDateTime;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Live price checks every few minutes in market hours, the evening score check, and push delivery. ShedLock keeps
 * each job on one app instance. Turned off with {@code minerva-alpha.alerts.scheduling.enabled=false} (tests).
 */
@Component
@ConditionalOnBooleanProperty(name = "minerva-alpha.alerts.scheduling.enabled", matchIfMissing = true)
class AlertScheduler {

    private static final String ZONE = "${minerva-alpha.alerts.market-zone:America/New_York}";

    private final AlertEvaluator evaluator;
    private final PushSender push;
    private final AlertProperties properties;
    private final Clock clock;

    AlertScheduler(AlertEvaluator evaluator, PushSender push, AlertProperties properties, Clock clock) {
        this.evaluator = evaluator;
        this.push = push;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(cron = "${minerva-alpha.alerts.scheduling.live-cron:0 */5 9-16 * * MON-FRI}", zone = ZONE)
    @SchedulerLock(name = "alerts-live-prices", lockAtMostFor = "PT10M")
    void checkLivePrices() {
        if (marketOpen()) {
            evaluator.checkLivePrices();
        }
    }

    @Scheduled(cron = "${minerva-alpha.alerts.scheduling.scores-cron:0 30 19 * * MON-FRI}", zone = ZONE)
    @SchedulerLock(name = "alerts-scores")
    void checkScores() {
        evaluator.checkScores();
    }

    @Scheduled(cron = "${minerva-alpha.alerts.scheduling.push-cron:*/20 * * * * *}")
    @SchedulerLock(name = "alerts-push", lockAtMostFor = "PT5M")
    void sendPush() {
        push.sendPending();
    }

    /** Within the regular session on a weekday (holidays aren't known; the quote then just doesn't move). */
    private boolean marketOpen() {
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(properties.marketZone()));
        if (now.getDayOfWeek() == DayOfWeek.SATURDAY || now.getDayOfWeek() == DayOfWeek.SUNDAY) {
            return false;
        }
        LocalTime time = now.toLocalTime();
        return !time.isBefore(properties.marketOpen()) && !time.isAfter(properties.marketClose());
    }
}
