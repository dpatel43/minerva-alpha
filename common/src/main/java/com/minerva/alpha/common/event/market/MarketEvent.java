package com.minerva.alpha.common.event.market;

/**
 * A market data event that is published to Kafka after the surrounding transaction commits. Modules publish these
 * with Spring's {@code ApplicationEventPublisher}; the Kafka module forwards them, so modules don't depend on Kafka.
 */
public interface MarketEvent {

    /** Kafka topic, one of {@link MarketTopics}. */
    String topic();

    /** Kafka record key (partitioning). */
    String key();
}
