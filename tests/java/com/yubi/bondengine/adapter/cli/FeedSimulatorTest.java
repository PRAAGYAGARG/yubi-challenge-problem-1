package com.yubi.bondengine.adapter.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubi.bondengine.adapter.in.cli.FeedSimulator;
import com.yubi.bondengine.adapter.in.kafka.MarketEventJsonCodec;
import com.yubi.bondengine.domain.marketdata.MarketEvent;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FeedSimulatorTest {

    @Test
    void generatesDeterministicStreamAndRoundTripsThroughJsonCodec() throws Exception {
        List<MarketEvent> a = FeedSimulator.generateEvents();
        List<MarketEvent> b = FeedSimulator.generateEvents();
        assertEquals(696, a.size());
        assertEquals(a, b);

        ObjectMapper mapper = new ObjectMapper();
        for (int i : new int[]{0, 11, 31, 231}) {
            String json = MarketEventJsonCodec.encode(mapper, a.get(i));
            MarketEvent decoded = MarketEventJsonCodec.decode(mapper, json);
            assertEquals(a.get(i), decoded);
        }

        assertThrows(IllegalArgumentException.class, () -> MarketEventJsonCodec.decode(mapper, "[]"));
        assertThrows(IllegalArgumentException.class, () -> MarketEventJsonCodec.decode(mapper, "{\"feedId\":\"F\"}"));

        @SuppressWarnings("unchecked")
        KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
        when(template.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));

        FeedSimulator sim = new FeedSimulator(template, mapper, "market-data.events", FeedSimulator.DEFAULT_SEED);
        sim.run();

        verify(template, times(696)).send(anyString(), anyString(), anyString());
        verify(template, times(1)).flush();
    }
}
