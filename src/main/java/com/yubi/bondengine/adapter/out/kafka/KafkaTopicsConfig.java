package com.yubi.bondengine.adapter.out.kafka;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Declares Kafka topics provisioned by KafkaAdmin (Section 10.3, 10.4).
 */
@Configuration
@Profile({"stack", "integration", "feed-sim"})
public class KafkaTopicsConfig {

    @Bean
    public NewTopic marketDataTopic(
            @Value("${bond.kafka.topics.market-data:market-data.events}") String name,
            @Value("${bond.kafka.partitions:3}") int partitions,
            @Value("${bond.kafka.replication-factor:1}") short replicationFactor) {
        return TopicBuilder.name(name)
                .partitions(partitions)
                .replicas(replicationFactor)
                .build();
    }

    @Bean
    public NewTopic marketDataDlqTopic(
            @Value("${bond.kafka.topics.dlq:market-data.events.dlq}") String name,
            @Value("${bond.kafka.partitions:3}") int partitions,
            @Value("${bond.kafka.replication-factor:1}") short replicationFactor) {
        return TopicBuilder.name(name)
                .partitions(partitions)
                .replicas(replicationFactor)
                .build();
    }

    @Bean
    public NewTopic pricingResultsTopic(
            @Value("${bond.kafka.topics.results:pricing.results}") String name,
            @Value("${bond.kafka.partitions:3}") int partitions,
            @Value("${bond.kafka.replication-factor:1}") short replicationFactor) {
        return TopicBuilder.name(name)
                .partitions(partitions)
                .replicas(replicationFactor)
                .build();
    }
}
