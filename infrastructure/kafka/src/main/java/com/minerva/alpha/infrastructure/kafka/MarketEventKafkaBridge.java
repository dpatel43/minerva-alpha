package com.minerva.alpha.infrastructure.kafka;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import com.minerva.alpha.common.event.market.MarketEvent;

/**
 * Forwards {@link MarketEvent}s to Kafka after the publishing transaction commits, so consumers never see data that
 * was rolled back. Outside a transaction the event is sent straight away.
 *
 * <p>A failed send is logged and dropped: the data is already saved, and the scheduled jobs pick it up later.
 */
@Component
class MarketEventKafkaBridge {

    private static final Logger log = LoggerFactory.getLogger(MarketEventKafkaBridge.class);

    private final KafkaTemplate<Object, Object> kafka;

    MarketEventKafkaBridge(KafkaTemplate<Object, Object> kafka) {
        this.kafka = kafka;
    }

    @TransactionalEventListener(fallbackExecution = true)
    void forward(MarketEvent event) {
        try {
            kafka.send(event.topic(), event.key(), event).whenComplete((result, error) -> {
                if (error != null) {
                    log.warn("Couldn't publish {} to {}: {}", event, event.topic(), error.getMessage());
                } else {
                    log.debug("Published {} to {}", event, event.topic());
                }
            });
        } catch (RuntimeException e) {
            log.warn("Couldn't publish {} to {}: {}", event, event.topic(), e.getMessage());
        }
    }
}
