package com.yubi.bondengine.adapter.in.kafka;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yubi.bondengine.domain.marketdata.MarketEvent;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * JSON codec supporting Section 10.3 canonical envelopes ({@code payload}) and flat event forms.
 */
public final class MarketEventJsonCodec {

    private MarketEventJsonCodec() {
    }

    public static MarketEvent decode(ObjectMapper mapper, String rawJson) throws IOException {
        JsonNode root = mapper.readTree(rawJson);
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("MarketEvent JSON must be an object");
        }
        JsonNode payload = root.has("payload") && root.get("payload").isObject()
                ? root.get("payload")
                : root;

        int schemaVersion = root.hasNonNull("schemaVersion") ? root.get("schemaVersion").asInt() : 1;
        String eventId = textOrNull(root, "eventId");
        String feedId = requiredText(root, "feedId");
        if (!root.hasNonNull("seq") || !root.get("seq").canConvertToLong()) {
            throw new IllegalArgumentException("Missing or invalid seq");
        }
        long seq = root.get("seq").asLong();
        MarketEvent.EventType type = MarketEvent.EventType.valueOf(requiredText(root, "type"));
        String eventTime = textOrNull(root, "eventTime");

        return new MarketEvent(
                schemaVersion,
                eventId,
                feedId,
                seq,
                type,
                eventTime,
                textOrNull(payload, "curveId"),
                textOrNull(payload, "currency"),
                decOrNull(payload, "tenorYears"),
                decOrNull(payload, "zeroRate"),
                textOrNull(payload, "instrumentId"),
                decOrNull(payload, "bid"),
                decOrNull(payload, "ask"),
                decOrNull(payload, "cleanPrice"),
                decOrNull(payload, "yield"),
                decOrNull(payload, "price"),
                decOrNull(payload, "quantity"),
                dateOrNull(payload, "asOfDate"));
    }

    public static String encode(ObjectMapper mapper, MarketEvent event) throws IOException {
        ObjectNode root = mapper.createObjectNode();
        root.put("schemaVersion", event.schemaVersion());
        if (event.eventId() != null) {
            root.put("eventId", event.eventId());
        }
        root.put("feedId", event.feedId());
        root.put("seq", event.seq());
        root.put("type", event.type().name());
        if (event.eventTime() != null) {
            root.put("eventTime", event.eventTime());
        }
        ObjectNode payload = root.putObject("payload");
        switch (event.type()) {
            case CURVE_POINT -> {
                payload.put("curveId", event.curveId());
                payload.put("currency", event.currency());
                payload.put("tenorYears", event.tenorYears().toPlainString());
                payload.put("zeroRate", event.zeroRate().toPlainString());
            }
            case BOND_QUOTE -> {
                payload.put("instrumentId", event.instrumentId());
                putDec(payload, "bid", event.bid());
                putDec(payload, "ask", event.ask());
                putDec(payload, "cleanPrice", event.cleanPrice());
                putDec(payload, "yield", event.yield());
            }
            case DEMAND_OBS -> {
                payload.put("instrumentId", event.instrumentId());
                putDec(payload, "price", event.price());
                putDec(payload, "quantity", event.quantity());
            }
            case SNAPSHOT_COMMIT -> {
                if (event.asOfDate() != null) {
                    payload.put("asOfDate", event.asOfDate().toString());
                }
            }
        }
        return mapper.writeValueAsString(root);
    }

    private static void putDec(ObjectNode node, String field, BigDecimal val) {
        if (val != null) {
            node.put(field, val.toPlainString());
        }
    }

    private static String requiredText(JsonNode node, String field) {
        String val = textOrNull(node, field);
        if (val == null || val.isBlank()) {
            throw new IllegalArgumentException("Missing required field: " + field);
        }
        return val;
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode child = node.get(field);
        return child == null || child.isNull() ? null : child.asText();
    }

    private static BigDecimal decOrNull(JsonNode node, String field) {
        JsonNode child = node.get(field);
        if (child == null || child.isNull()) {
            return null;
        }
        return child.isNumber() ? child.decimalValue() : new BigDecimal(child.asText());
    }

    private static LocalDate dateOrNull(JsonNode node, String field) {
        String text = textOrNull(node, field);
        return text == null ? null : LocalDate.parse(text);
    }
}
