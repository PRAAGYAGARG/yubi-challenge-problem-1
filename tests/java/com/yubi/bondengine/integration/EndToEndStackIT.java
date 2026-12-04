package com.yubi.bondengine.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubi.bondengine.adapter.in.cli.FeedSimulator;
import com.yubi.bondengine.adapter.in.kafka.MarketEventJsonCodec;
import com.yubi.bondengine.application.port.out.MarketDataRepository;
import com.yubi.bondengine.domain.marketdata.MarketDataSnapshot;
import com.yubi.bondengine.domain.marketdata.MarketEvent;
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
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("integration")
@ActiveProfiles("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EndToEndStackIT extends AbstractIntegrationTest {

    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    MarketDataRepository marketDataRepository;

    @Autowired
    TestRestTemplate restTemplate;

    @Test
    void curvePricingReplaysDeterministicallyAfterSubsequentFeedCommitsAndPublishesResultEvent() throws Exception {
        List<MarketEvent> allEvents = FeedSimulator.generateEvents(20261204L, "IT-E2E-1", 2);
        int eventsPerCommit = allEvents.size() / 2;

        for (int i = 0; i < eventsPerCommit; i++) {
            MarketEvent ev = allEvents.get(i);
            kafkaTemplate.send("market-data.events", ev.feedId(), MarketEventJsonCodec.encode(objectMapper, ev))
                    .get(10, TimeUnit.SECONDS);
        }

        MarketDataSnapshot snap1 = awaitSnapshot("IT-E2E-1", eventsPerCommit);

        String curvePricePayload = """
                {
                  "termSheet": {
                    "instrumentId": "INR-E2E-1",
                    "type": "FIXED",
                    "currency": "INR",
                    "faceValue": "100",
                    "issueDate": "2024-12-04",
                    "maturityDate": "2029-12-04",
                    "couponFrequency": "SEMI_ANNUAL",
                    "couponRates": [{"effectiveFrom": "2024-12-04", "rate": "0.072"}],
                    "dayCount": "ACT_365F",
                    "businessDayConvention": "MODIFIED_FOLLOWING",
                    "calendarId": "IN-SAMPLE",
                    "endOfMonth": false,
                    "stubRule": "NONE",
                    "redemptionPercent": "100"
                  },
                  "settlementDate": "2026-12-04",
                  "compoundingFrequency": 2,
                  "pricing": {
                    "mode": "CURVE",
                    "curveId": "INR-GSEC",
                    "snapshotId": "%d",
                    "spreadBps": "25"
                  },
                  "options": {"tier": "EXACT", "oracle": "ALWAYS", "includeTrace": true}
                }
                """.formatted(snap1.snapshotId());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> priceResp = restTemplate.postForEntity(
                "/v1/price", new HttpEntity<>(curvePricePayload, headers), String.class);
        assertEquals(200, priceResp.getStatusCode().value(), () -> "Unexpected response: " + priceResp.getBody());

        JsonNode priceJson = objectMapper.readTree(priceResp.getBody());
        String inputHash = priceJson.get("inputHash").asText();
        String outputHash = priceJson.get("outputHash").asText();
        assertTrue(priceJson.get("diagnostics").get("tracePersisted").asBoolean());
        assertEquals(snap1.snapshotId().longValue(),
                priceJson.get("trace").get("marketData").get("snapshotId").asLong());

        for (int i = eventsPerCommit; i < allEvents.size(); i++) {
            MarketEvent ev = allEvents.get(i);
            kafkaTemplate.send("market-data.events", ev.feedId(), MarketEventJsonCodec.encode(objectMapper, ev))
                    .get(10, TimeUnit.SECONDS);
        }
        awaitSnapshot("IT-E2E-1", allEvents.size());

        String replayPayload = "{\"inputHash\":\"" + inputHash + "\"}";
        ResponseEntity<String> replayResp = restTemplate.postForEntity(
                "/v1/replay", new HttpEntity<>(replayPayload, headers), String.class);
        assertEquals(200, replayResp.getStatusCode().value(), () -> "Unexpected replay: " + replayResp.getBody());
        JsonNode replayJson = objectMapper.readTree(replayResp.getBody());
        assertEquals("MATCH", replayJson.get("outcome").asText());
        assertEquals(outputHash, replayJson.get("actualOutputHash").asText());

        try (Consumer<String, String> resConsumer = createResultConsumer()) {
            resConsumer.subscribe(List.of("pricing.results"));
            boolean found = false;
            long deadline = System.currentTimeMillis() + 15_000L;
            while (System.currentTimeMillis() < deadline && !found) {
                ConsumerRecords<String, String> recs = resConsumer.poll(Duration.ofMillis(400));
                for (var rec : recs) {
                    if (rec.value() != null && rec.value().contains(inputHash) && rec.value().contains(outputHash)) {
                        found = true;
                        break;
                    }
                }
            }
            assertTrue(found, "pricing.results Kafka topic must receive result event for " + inputHash);
        }
    }

    private MarketDataSnapshot awaitSnapshot(String feedId, long minSeq) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 30_000L;
        while (System.currentTimeMillis() < deadline) {
            Optional<MarketDataSnapshot> snap = marketDataRepository.findLatest(feedId);
            if (snap.isPresent() && snap.get().feedSeqTo() >= minSeq) {
                return snap.get();
            }
            Thread.sleep(250L);
        }
        throw new AssertionError("Timed out waiting for snapshot " + feedId + " >= " + minSeq);
    }

    private Consumer<String, String> createResultConsumer() {
        Map<String, Object> props = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-results-verifier",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        return new DefaultKafkaConsumerFactory<String, String>(props).createConsumer();
    }
}
