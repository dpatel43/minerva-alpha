package com.minerva.alpha.infrastructure.kafka;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;

import com.minerva.alpha.common.event.market.MarketTopics;

/**
 * Creates Minerva Alpha's topics at startup (Spring's {@code KafkaAdmin}), instead of relying on the broker's
 * auto-create setting.
 */
@Configuration(proxyBeanMethods = false)
class KafkaTopicsConfiguration {

    @Bean
    KafkaAdmin.NewTopics minervaAlphaTopics(TopicProperties properties) {
        return new KafkaAdmin.NewTopics(MarketTopics.ALL.stream()
                .map(name -> TopicBuilder.name(name)
                        .partitions(properties.partitions())
                        .replicas(properties.replicas())
                        .build())
                .toArray(NewTopic[]::new));
    }

    /** {@code minerva-alpha.kafka.topics.*}: replicas is 1 on the single local broker. */
    @ConfigurationProperties("minerva-alpha.kafka.topics")
    record TopicProperties(@DefaultValue("3") int partitions, @DefaultValue("1") int replicas) {
    }
}
