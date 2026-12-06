package com.minerva.alpha.alerts;

import java.time.Clock;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Fires one alert in its own transaction: records the event and, for one-shot alerts, switches the alert off. The
 * conditional update makes sure an alert checked by two paths at once (live prices and the daily close) fires once.
 */
@Component
class AlertTrigger {

    private static final Logger log = LoggerFactory.getLogger(AlertTrigger.class);

    private final AlertRepository alerts;
    private final AlertEventRepository events;
    private final TransactionTemplate transactions;
    private final Clock clock;

    AlertTrigger(AlertRepository alerts, AlertEventRepository events, TransactionTemplate transactions, Clock clock) {
        this.alerts = alerts;
        this.events = events;
        this.transactions = transactions;
        this.clock = clock;
    }

    /**
     * @param dedupeKey for repeating alerts, identifies the occurrence (a redelivered one is ignored); null otherwise
     * @return whether the alert fired
     */
    boolean fire(Alert alert, String dedupeKey, String title, String body) {
        try {
            Boolean fired = transactions.execute(status -> {
                Instant now = clock.instant();
                if (alert.getKind().repeats()) {
                    if (events.existsByAlertIdAndDedupeKey(alert.getId(), dedupeKey)
                            || alerts.fireRepeating(alert.getId(), now) == 0) {
                        return false;
                    }
                } else if (alerts.fireOnce(alert.getId(), now) == 0) {
                    return false;
                }
                events.save(new AlertEvent(alert, dedupeKey, truncate(title, 120), truncate(body, 500), now));
                return true;
            });
            if (Boolean.TRUE.equals(fired)) {
                log.info("Alert {} fired: {} {}", alert.getId(), alert.getTicker(), alert.getKind());
            }
            return Boolean.TRUE.equals(fired);
        } catch (RuntimeException e) {
            log.warn("Couldn't fire alert {} ({} {}): {}", alert.getId(), alert.getTicker(), alert.getKind(),
                    e.getMessage());
            return false;
        }
    }

    private static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }
}
