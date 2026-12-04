package com.yubi.bondengine.adapter.in.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubi.bondengine.application.MarketDataService;
import com.yubi.bondengine.domain.marketdata.MarketEvent;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Inbound Kafka consumer ingesting {@code market-data.events} with manual post-commit acknowledgment (Section 10.4, 10.5, 13.3).
 */
@Component
@Profile({"stack", "integration"})
public class MarketDataConsumer {

    private final MarketDataService marketDataService;
    private final ObjectMapper objectMapper;

    public MarketDataConsumer(MarketDataService marketDataService, ObjectMapper objectMapper) {
        this.marketDataService = Objects.requireNonNull(marketDataService, "marketDataService");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    @KafkaListener(
            topics = "${bond.kafka.topics.market-data:market-data.events}",
            groupId = "${spring.kafka.consumer.group-id:bond-engine-md}",
            concurrency = "${bond.kafka.concurrency:3}")
    public void onMessage(ConsumerRecord<String, String> record, Acknowledgment ack) throws IOException {
        MarketEvent event = MarketEventJsonCodec.decode(objectMapper, record.value());
        marketDataService.onEvents(List.of(event));
        ack.acknowledge();
    }
}
