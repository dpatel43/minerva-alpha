package com.minerva.alpha.alerts;

import java.time.Clock;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * The alert jobs' numbers for Prometheus ({@code /actuator/prometheus}), shown on the Grafana dashboard "Minerva Alpha:
 * Alerts". Every series is bounded (no ticker or user tags).
 *
 * <ul>
 *   <li>{@code alerts_fired_total{source}}: alerts fired by the live check, the daily close or a score change</li>
 *   <li>{@code alerts_live_runs_total{result}}: live price check runs, {@code checked} or {@code market_closed}</li>
 *   <li>{@code alerts_live_symbols} / {@code alerts_live_symbols_limit}: symbols in the last live check, and the
 *       most it checks (the rest wait for the daily close)</li>
 *   <li>{@code alerts_push_events_total{status}}: push outcomes per event</li>
 *   <li>{@code alerts_push_tokens_removed_total}: phone tokens Expo reported as no longer registered</li>
 *   <li>{@code alerts_push_oldest_pending_seconds}: age of the oldest event still waiting to be pushed (0 when none)</li>
 * </ul>
 */
@Component
class AlertMetrics {

    enum Source { LIVE, DAILY_CLOSE, SCORE }

    private final Map<Source, Counter> fired;
    private final Counter liveChecked;
    private final Counter liveMarketClosed;
    private final AtomicInteger liveSymbols = new AtomicInteger();
    private final Map<AlertEvent.PushStatus, Counter> pushed;
    private final Counter pushRetried;
    private final Counter tokensRemoved;

    AlertMetrics(MeterRegistry registry, AlertEventRepository events, AlertProperties properties, Clock clock) {
        fired = new EnumMap<>(Source.class);
        for (Source source : Source.values()) {
            fired.put(source, Counter.builder("alerts.fired").description("Alerts fired")
                    .tag("source", source.name().toLowerCase()).register(registry));
        }
        liveChecked = liveRuns(registry, "checked");
        liveMarketClosed = liveRuns(registry, "market_closed");
        Gauge.builder("alerts.live.symbols", liveSymbols, AtomicInteger::get)
                .description("Symbols checked by the last live price check").register(registry);
        Gauge.builder("alerts.live.symbols.limit", properties, p -> p.liveMaxSymbols())
                .description("Most symbols a live price check covers").register(registry);
        pushed = new EnumMap<>(AlertEvent.PushStatus.class);
        for (AlertEvent.PushStatus status : AlertEvent.PushStatus.values()) {
            if (status != AlertEvent.PushStatus.PENDING) {
                pushed.put(status, pushEvents(registry, status.name().toLowerCase()));
            }
        }
        pushRetried = pushEvents(registry, "retry");
        tokensRemoved = Counter.builder("alerts.push.tokens.removed")
                .description("Push tokens removed because Expo reported them unregistered").register(registry);
        // One indexed lookup (push_status, triggered_at) per scrape
        Gauge.builder("alerts.push.oldest.pending", events, e -> e
                        .findFirstByPushStatusOrderByTriggeredAtAsc(AlertEvent.PushStatus.PENDING)
                        .map(event -> Math.max(0, Duration.between(event.getTriggeredAt(), clock.instant()).toSeconds()))
                        .orElse(0L))
                .baseUnit("seconds").description("Age of the oldest alert event waiting to be pushed")
                .register(registry);
    }

    void fired(Source source, int count) {
        if (count > 0) {
            fired.get(source).increment(count);
        }
    }

    void liveRun(boolean marketOpen) {
        (marketOpen ? liveChecked : liveMarketClosed).increment();
    }

    void liveSymbols(int count) {
        liveSymbols.set(count);
    }

    void pushed(AlertEvent.PushStatus status, int count) {
        Counter counter = pushed.get(status);
        if (counter != null && count > 0) {
            counter.increment(count);
        }
    }

    void pushRetried(int count) {
        if (count > 0) {
            pushRetried.increment(count);
        }
    }

    void tokensRemoved(int count) {
        if (count > 0) {
            tokensRemoved.increment(count);
        }
    }

    private static Counter liveRuns(MeterRegistry registry, String result) {
        return Counter.builder("alerts.live.runs").description("Live price check runs").tag("result", result)
                .register(registry);
    }

    private static Counter pushEvents(MeterRegistry registry, String status) {
        return Counter.builder("alerts.push.events").description("Alert events by push outcome").tag("status", status)
                .register(registry);
    }
}
