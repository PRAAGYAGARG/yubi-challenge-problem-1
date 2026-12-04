package com.yubi.bondengine.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubi.bondengine.adapter.in.cli.FeedSimulator;
import com.yubi.bondengine.adapter.in.kafka.MarketEventJsonCodec;
import com.yubi.bondengine.application.port.out.FeedCursorRepository;
import com.yubi.bondengine.application.port.out.MarketDataRepository;
import com.yubi.bondengine.domain.marketdata.MarketDataSnapshot;
import com.yubi.bondengine.domain.marketdata.MarketEvent;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("integration")
@ActiveProfiles("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class KafkaMarketDataIT extends AbstractIntegrationTest {

    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    MarketDataRepository marketDataRepository;

    @Autowired
    FeedCursorRepository feedCursorRepository;

    @Test
    void consumesValidCommitAdvancesCursorAndRoutesMalformedAndSequenceGapsToDlq() throws Exception {
        List<MarketEvent> commit1 = FeedSimulator.generateEvents(20261204L, "IT-KFK-1", 1);
        for (MarketEvent ev : commit1) {
            kafkaTemplate.send("market-data.events", ev.feedId(), MarketEventJsonCodec.encode(objectMapper, ev))
                    .get(10, TimeUnit.SECONDS);
        }

        Optional<MarketDataSnapshot> snapshot = Optional.empty();
        long deadline = System.currentTimeMillis() + 30_000L;
        while (System.currentTimeMillis() < deadline) {
            snapshot = marketDataRepository.findLatest("IT-KFK-1");
            if (snapshot.isPresent()) {
                break;
            }
            Thread.sleep(250L);
        }
        assertTrue(snapshot.isPresent(), "Snapshot for IT-KFK-1 must be persisted");
        assertEquals(commit1.size(), feedCursorRepository.getLastSeq("IT-KFK-1"));

        try (Consumer<String, String> dlqConsumer = createDlqConsumer()) {
            dlqConsumer.subscribe(List.of("market-data.events.dlq"));

            kafkaTemplate.send("market-data.events", "IT-BAD", "{malformed-json").get(10, TimeUnit.SECONDS);
            MarketEvent ev1 = MarketEvent.curvePoint("g1", "IT-GAP", 1L, "2026-12-04T09:00:00Z",
                    "INR-GSEC", "INR", new BigDecimal("1"), new BigDecimal("0.06"));
            MarketEvent evGap = MarketEvent.curvePoint("g3", "IT-GAP", 3L, "2026-12-04T09:00:01Z",
                    "INR-GSEC", "INR", new BigDecimal("2"), new BigDecimal("0.065"));
            kafkaTemplate.send("market-data.events", "IT-GAP", MarketEventJsonCodec.encode(objectMapper, ev1))
                    .get(10, TimeUnit.SECONDS);
            kafkaTemplate.send("market-data.events", "IT-GAP", MarketEventJsonCodec.encode(objectMapper, evGap))
                    .get(10, TimeUnit.SECONDS);

            boolean seenMalformed = false;
            boolean seenGap = false;
            long dlqDeadline = System.currentTimeMillis() + 20_000L;
            while (System.currentTimeMillis() < dlqDeadline && (!seenMalformed || !seenGap)) {
                ConsumerRecords<String, String> recs = dlqConsumer.poll(Duration.ofMillis(500));
                for (var rec : recs) {
                    if ("{malformed-json".equals(rec.value())) {
                        seenMalformed = true;
                    }
                    if (rec.value() != null && rec.value().contains("SEQUENCE_GAP")) {
                        seenGap = true;
                    }
                }
            }
            assertTrue(seenMalformed, "Malformed record must be routed to DLQ");
            assertTrue(seenGap, "Sequence gap batch must be routed to DLQ");
            assertEquals(0L, feedCursorRepository.getLastSeq("IT-GAP"));
        }
    }

    private Consumer<String, String> createDlqConsumer() {
        Map<String, Object> props = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-dlq-verifier",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        return new DefaultKafkaConsumerFactory<String, String>(props).createConsumer();
    }
}
