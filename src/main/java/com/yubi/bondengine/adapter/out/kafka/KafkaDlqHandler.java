package com.yubi.bondengine.adapter.out.kafka;

import com.yubi.bondengine.application.MarketDataService;
import com.yubi.bondengine.domain.marketdata.MarketEvent;
import com.yubi.bondengine.domain.trace.CanonicalJson;
import com.yubi.bondengine.domain.trace.JsonValue;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Publishes rejected or sequence-gap market-data batches to {@code market-data.events.dlq} (Section 10.4, 10.5).
 */
@Component
@Profile({"stack", "integration"})
public class KafkaDlqHandler implements MarketDataService.DlqHandler {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final String dlqTopic;

    public KafkaDlqHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${bond.kafka.topics.dlq:market-data.events.dlq}") String dlqTopic) {
        this.kafkaTemplate = Objects.requireNonNull(kafkaTemplate, "kafkaTemplate");
        this.dlqTopic = Objects.requireNonNull(dlqTopic, "dlqTopic");
    }

    @Override
    public void publish(String feedId, List<MarketEvent> events, String errorCode, String errorMessage) {
        List<JsonValue> eventJsonList = new ArrayList<>(events.size());
        for (MarketEvent ev : events) {
            JsonValue.ObjectBuilder eb = JsonValue.objectBuilder()
                    .putInt("schemaVersion", ev.schemaVersion())
                    .putString("eventId", ev.eventId())
                    .putString("feedId", ev.feedId())
                    .putInt("seq", ev.seq())
                    .putString("type", ev.type().name())
                    .putString("eventTime", ev.eventTime());
            if (ev.curveId() != null) {
                eb.putString("curveId", ev.curveId());
            }
            if (ev.instrumentId() != null) {
                eb.putString("instrumentId", ev.instrumentId());
            }
            eventJsonList.add(eb.build());
        }
        JsonValue payload = JsonValue.objectBuilder()
                .putString("feedId", feedId)
                .putString("errorCode", errorCode)
                .putString("errorMessage", errorMessage)
                .put("events", new JsonValue.JsonArray(eventJsonList))
                .build();
        ProducerRecord<String, String> record = new ProducerRecord<>(dlqTopic, feedId, CanonicalJson.write(payload));
        if (errorCode != null) {
            record.headers().add("errorCode", errorCode.getBytes(StandardCharsets.UTF_8));
        }
        if (errorMessage != null) {
            record.headers().add("errorMessage", errorMessage.getBytes(StandardCharsets.UTF_8));
        }
        kafkaTemplate.send(record);
    }
}
