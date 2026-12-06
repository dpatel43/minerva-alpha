package com.minerva.alpha.alerts;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends pending alert events to the users' phones through Expo, oldest first. Each event becomes one message per
 * registered phone; the event is SENT if Expo accepted at least one. Tokens Expo reports as no longer registered are
 * removed. Receipts (Apple's or Google's later verdict) aren't checked yet.
 */
@Component
public class PushSender {

    private static final Logger log = LoggerFactory.getLogger(PushSender.class);

    private final AlertEventRepository events;
    private final PushDeviceRepository devices;
    private final ExpoPushClient expo;
    private final TransactionTemplate transactions;
    private final AlertProperties properties;
    private final AlertMetrics metrics;
    private final Clock clock;

    PushSender(AlertEventRepository events, PushDeviceRepository devices, ExpoPushClient expo,
            TransactionTemplate transactions, AlertProperties properties, AlertMetrics metrics, Clock clock) {
        this.metrics = metrics;
        this.events = events;
        this.devices = devices;
        this.expo = expo;
        this.transactions = transactions;
        this.properties = properties;
        this.clock = clock;
    }

    /** Sends one batch of pending events. @return events marked SENT */
    public int sendPending() {
        if (!properties.push().enabled()) {
            return 0;
        }
        try {
            return sendBatch();
        } catch (RuntimeException e) {
            log.warn("Push delivery failed: {}", e.getMessage());
            return 0;
        }
    }

    private int sendBatch() {
        List<AlertEvent> pending = events.findByPushStatusOrderByTriggeredAtAsc(AlertEvent.PushStatus.PENDING,
                Limit.of(properties.push().batchSize()));
        if (pending.isEmpty()) {
            return 0;
        }
        Instant oldest = clock.instant().minus(properties.push().maxAge());
        List<UUID> expired = new ArrayList<>();
        List<UUID> noDevices = new ArrayList<>();
        Map<UUID, List<PushDevice>> byUser = devices.findByUserIdIn(
                        pending.stream().map(AlertEvent::getUserId).collect(Collectors.toSet())).stream()
                .collect(Collectors.groupingBy(PushDevice::getUserId));

        List<Outgoing> outgoing = new ArrayList<>();
        for (AlertEvent event : pending) {
            if (event.getTriggeredAt().isBefore(oldest)) {
                expired.add(event.getId());
                continue;
            }
            List<PushDevice> phones = byUser.getOrDefault(event.getUserId(), List.of());
            if (phones.isEmpty()) {
                noDevices.add(event.getId());
                continue;
            }
            for (PushDevice phone : phones) {
                outgoing.add(new Outgoing(event, phone.getToken(), message(event, phone.getToken())));
            }
        }

        Set<UUID> sent = new HashSet<>();
        Set<UUID> attempted = new HashSet<>();
        Set<UUID> failedRequest = new HashSet<>();
        Set<String> goneTokens = new HashSet<>();
        for (int from = 0; from < outgoing.size(); from += ExpoPushClient.MAX_MESSAGES) {
            List<Outgoing> chunk = outgoing.subList(from, Math.min(from + ExpoPushClient.MAX_MESSAGES, outgoing.size()));
            chunk.forEach(o -> attempted.add(o.event().getId()));
            try {
                List<ExpoPushClient.Ticket> tickets = expo.send(chunk.stream().map(Outgoing::message).toList());
                for (int i = 0; i < tickets.size(); i++) {
                    ExpoPushClient.Ticket ticket = tickets.get(i);
                    Outgoing o = chunk.get(i);
                    if (ticket.ok()) {
                        sent.add(o.event().getId());
                    } else {
                        if (ExpoPushClient.DEVICE_NOT_REGISTERED.equals(ticket.error())) {
                            goneTokens.add(o.token());
                        }
                        log.info("Expo refused push for event {}: {} ({})", o.event().getId(), ticket.message(),
                                ticket.error());
                    }
                }
            } catch (RuntimeException e) {
                log.warn("Expo push request failed: {}", e.getMessage());
                chunk.forEach(o -> failedRequest.add(o.event().getId()));
            }
        }

        // An event whose request failed is retried, unless another of its messages got through.
        Map<AlertEvent.PushStatus, List<UUID>> outcome = new LinkedHashMap<>();
        List<UUID> retry = new ArrayList<>();
        for (AlertEvent event : pending) {
            UUID id = event.getId();
            if (!attempted.contains(id)) {
                continue;
            }
            if (sent.contains(id)) {
                outcome.computeIfAbsent(AlertEvent.PushStatus.SENT, k -> new ArrayList<>()).add(id);
            } else if (failedRequest.contains(id) && event.getPushAttempts() + 1 < properties.push().maxAttempts()) {
                retry.add(id);
            } else {
                outcome.computeIfAbsent(AlertEvent.PushStatus.FAILED, k -> new ArrayList<>()).add(id);
            }
        }
        transactions.executeWithoutResult(status -> {
            outcome.forEach((pushStatus, ids) -> events.recordPush(ids, pushStatus));
            if (!retry.isEmpty()) {
                events.recordPush(retry, AlertEvent.PushStatus.PENDING);
            }
            if (!expired.isEmpty()) {
                events.setPushStatus(expired, AlertEvent.PushStatus.EXPIRED);
            }
            if (!noDevices.isEmpty()) {
                events.setPushStatus(noDevices, AlertEvent.PushStatus.NO_DEVICES);
            }
            if (!goneTokens.isEmpty()) {
                devices.deleteTokens(goneTokens);
            }
        });
        // Counted after the commit, so a rolled-back batch isn't counted
        outcome.forEach((pushStatus, ids) -> metrics.pushed(pushStatus, ids.size()));
        metrics.pushRetried(retry.size());
        metrics.pushed(AlertEvent.PushStatus.EXPIRED, expired.size());
        metrics.pushed(AlertEvent.PushStatus.NO_DEVICES, noDevices.size());
        metrics.tokensRemoved(goneTokens.size());
        if (!goneTokens.isEmpty()) {
            log.info("Removed {} push tokens that are no longer registered", goneTokens.size());
        }
        return outcome.getOrDefault(AlertEvent.PushStatus.SENT, List.of()).size();
    }

    private static ExpoPushClient.Message message(AlertEvent event, String token) {
        Map<String, String> data = new LinkedHashMap<>();
        data.put("eventId", event.getId().toString());
        if (event.getAlertId() != null) {
            data.put("alertId", event.getAlertId().toString());
        }
        data.put("ticker", event.getTicker());
        data.put("kind", event.getKind().name());
        return new ExpoPushClient.Message(token, event.getTitle(), event.getBody(), data, "default", "high");
    }

    private record Outgoing(AlertEvent event, String token, ExpoPushClient.Message message) {
    }
}
