package com.minerva.alpha.alerts;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.minerva.alpha.common.market.UsMarketCalendar;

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
    private final AlertMetrics metrics;
    private final Clock clock;

    AlertScheduler(AlertEvaluator evaluator, PushSender push, AlertProperties properties, AlertMetrics metrics,
            Clock clock) {
        this.evaluator = evaluator;
        this.metrics = metrics;
        this.push = push;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(cron = "${minerva-alpha.alerts.scheduling.live-cron:0 */5 9-16 * * MON-FRI}", zone = ZONE)
    @SchedulerLock(name = "alerts-live-prices", lockAtMostFor = "PT10M")
    void checkLivePrices() {
        boolean open = marketOpen();
        metrics.liveRun(open);
        if (open) {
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

    /**
     * Within the session on a trading day: not on weekends, exchange holidays or configured closures, and until 13:00
     * on early-close days.
     */
    boolean marketOpen() {
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(properties.marketZone()));
        LocalDate today = now.toLocalDate();
        if (properties.extraClosures().contains(today)) {
            return false;
        }
        Optional<LocalTime> close = UsMarketCalendar.close(today);
        if (close.isEmpty()) {
            return false;
        }
        LocalTime end = UsMarketCalendar.isEarlyClose(today) ? close.get() : properties.marketClose();
        LocalTime time = now.toLocalTime();
        return !time.isBefore(properties.marketOpen()) && !time.isAfter(end);
    }
}
