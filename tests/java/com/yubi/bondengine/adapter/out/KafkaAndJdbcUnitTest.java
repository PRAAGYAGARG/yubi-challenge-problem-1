package com.yubi.bondengine.adapter.out;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubi.bondengine.adapter.in.kafka.MarketDataConsumer;
import com.yubi.bondengine.adapter.in.kafka.MarketEventJsonCodec;
import com.yubi.bondengine.adapter.out.jdbc.JdbcFeedCursorRepository;
import com.yubi.bondengine.adapter.out.jdbc.JdbcMarketDataRepository;
import com.yubi.bondengine.adapter.out.jdbc.JdbcOracleEventRepository;
import com.yubi.bondengine.adapter.out.jdbc.JdbcReplayAuditRepository;
import com.yubi.bondengine.adapter.out.jdbc.JdbcTraceRepository;
import com.yubi.bondengine.adapter.out.kafka.KafkaDlqHandler;
import com.yubi.bondengine.adapter.out.kafka.KafkaResultEventPublisher;
import com.yubi.bondengine.adapter.out.kafka.KafkaTopicsConfig;
import com.yubi.bondengine.application.MarketDataService;
import com.yubi.bondengine.application.port.out.TraceRepository;
import com.yubi.bondengine.config.KafkaConsumerConfig;
import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.marketdata.MarketDataSnapshot;
import com.yubi.bondengine.domain.marketdata.MarketEvent;
import com.yubi.bondengine.domain.marketdata.SnapshotBuilder;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingMode;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.model.Tier;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.solver.OracleMode;
import com.yubi.bondengine.domain.solver.OracleResult;
import com.yubi.bondengine.domain.solver.OracleVerdict;
import com.yubi.bondengine.domain.solver.SolveResult;
import com.yubi.bondengine.domain.trace.PricingTrace;
import com.yubi.bondengine.domain.trace.ReplayOutcome;
import com.yubi.bondengine.domain.trace.ReplayVerifier;
import com.yubi.bondengine.domain.trace.TraceBuilder;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KafkaAndJdbcUnitTest {

    private static PricingRequest sampleRequest(String instrId, long snapshotId) {
        TermSheet ts = new TermSheet(
                instrId,
                InstrumentType.FIXED,
                "USD",
                new BigDecimal("100"),
                LocalDate.of(2020, 1, 15),
                LocalDate.of(2025, 1, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.05"))),
                DayCountConvention.THIRTY_360_US,
                BusinessDayConvention.UNADJUSTED,
                "WEEKENDS",
                false,
                StubRule.NONE,
                List.of(),
                new BigDecimal("100"),
                CouponRounding.NONE);
        return new PricingRequest(
                ts,
                LocalDate.of(2021, 1, 15),
                Frequency.SEMI_ANNUAL,
                PricingMode.YIELD,
                new BigDecimal("0.04"),
                null,
                null,
                null,
                snapshotId,
                null,
                null,
                null,
                NumericPolicy.DEFAULT,
                OracleMode.ALWAYS,
                true,
                false);
    }

    @Test
    void kafkaAdaptersAndTopicsConfigWireCleanly() throws Exception {
        KafkaTopicsConfig topicsConfig = new KafkaTopicsConfig();
        assertEquals("market-data.events", topicsConfig.marketDataTopic("market-data.events", 3, (short) 1).name());
        assertEquals("market-data.events.dlq", topicsConfig.marketDataDlqTopic("market-data.events.dlq", 3, (short) 1).name());
        assertEquals("pricing.results", topicsConfig.pricingResultsTopic("pricing.results", 3, (short) 1).name());

        @SuppressWarnings("unchecked")
        KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
        when(template.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));
        when(template.send(ArgumentMatchers.<ProducerRecord<String, String>>any()))
                .thenReturn(CompletableFuture.completedFuture(null));

        KafkaConsumerConfig consumerConfig = new KafkaConsumerConfig();
        assertNotNull(consumerConfig.kafkaCommonErrorHandler(template, "market-data.events.dlq"));

        PricingRequest req = sampleRequest("UNIT-KFK-1", 7L);
        PricingEngine.PricingOutcome outcome = PricingEngine.price(req, CalendarRegistry.defaultRegistry());
        PricingTrace trace = TraceBuilder.build(req, outcome);

        KafkaResultEventPublisher publisher = new KafkaResultEventPublisher(template, "pricing.results");
        publisher.publish(req, trace, outcome);
        org.mockito.ArgumentCaptor<String> payloadCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(template).send(
                ArgumentMatchers.eq("pricing.results"),
                ArgumentMatchers.eq(trace.inputHash()),
                payloadCaptor.capture());
        String publishedJson = payloadCaptor.getValue();
        assertTrue(publishedJson.contains("\"schemaVersion\":1"));
        assertTrue(publishedJson.contains("\"settlementDate\":\"2021-01-15\""));
        assertTrue(publishedJson.contains("\"mode\":\"YIELD\""));
        assertTrue(publishedJson.contains("\"oracleVerdict\":\"SKIPPED\""));

        KafkaDlqHandler dlq = new KafkaDlqHandler(template, "market-data.events.dlq");
        MarketEvent ev1 = MarketEvent.curvePoint("e1", "F1", 1L, "2026-12-04T09:00:00Z",
                "INR-GSEC", "INR", BigDecimal.ONE, new BigDecimal("0.07"));
        dlq.publish("F1", List.of(ev1), "SEQUENCE_GAP", "Gap detected");
        verify(template).send(ArgumentMatchers.<ProducerRecord<String, String>>any());

        MarketDataService mdService = mock(MarketDataService.class);
        MarketDataConsumer consumer = new MarketDataConsumer(mdService, new ObjectMapper());
        Acknowledgment ack = mock(Acknowledgment.class);
        String json = MarketEventJsonCodec.encode(new ObjectMapper(), ev1);
        consumer.onMessage(new ConsumerRecord<>("market-data.events", 0, 0L, "F1", json), ack);
        verify(mdService).onEvents(List.of(ev1));
        verify(ack).acknowledge();
    }

    @Test
    @SuppressWarnings("unchecked")
    void jdbcRepositoriesExecuteParameterizedQueriesAndMapSnapshots() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        JdbcFeedCursorRepository cursorRepo = new JdbcFeedCursorRepository(jdbc);
        when(jdbc.query(anyString(), any(RowMapper.class), anyString()))
                .thenReturn(List.of())
                .thenReturn(List.of(42L));
        assertEquals(0L, cursorRepo.getLastSeq("F1"));
        assertEquals(42L, cursorRepo.getLastSeq("F1"));

        MarketDataSnapshot snap = SnapshotBuilder.applyCommit(null, "F1", List.of(
                MarketEvent.curvePoint("e1", "F1", 1L, "2026-12-04T09:00:00Z",
                        "INR-GSEC", "INR", BigDecimal.ONE, new BigDecimal("0.07")),
                MarketEvent.bondQuote("e2", "F1", 2L, "2026-12-04T09:00:00Z",
                        "IN-1", new BigDecimal("99.9"), new BigDecimal("100.1"),
                        new BigDecimal("100.0"), new BigDecimal("0.07")),
                MarketEvent.demandObs("e3", "F1", 3L, "2026-12-04T09:00:00Z",
                        "IN-1", new BigDecimal("100.0"), new BigDecimal("500")),
                MarketEvent.snapshotCommit("e4", "F1", 4L, "2026-12-04T09:00:00Z", LocalDate.of(2026, 12, 4))
        ));

        ResultSet snapRs = mock(ResultSet.class);
        when(snapRs.getLong("snapshot_id")).thenReturn(11L);
        when(snapRs.getString("feed_id")).thenReturn("F1");
        when(snapRs.getLong("feed_seq_to")).thenReturn(4L);
        when(snapRs.getDate("as_of_date")).thenReturn(Date.valueOf(LocalDate.of(2026, 12, 4)));
        when(snapRs.getString("content_canonical")).thenReturn(snap.contentCanonical());
        when(snapRs.getString("content_hash")).thenReturn(snap.contentHash());

        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenAnswer(inv -> {
            RowMapper<MarketDataSnapshot> rm = inv.getArgument(1);
            return List.of(rm.mapRow(snapRs, 0));
        });
        JdbcMarketDataRepository mdRepo = new JdbcMarketDataRepository(jdbc);
        MarketDataSnapshot persisted = mdRepo.saveSnapshotAndAdvanceCursor(snap, 4L);
        assertEquals(11L, persisted.snapshotId());
        assertEquals(snap.contentHash(), persisted.contentHash());
        assertTrue(mdRepo.findLatest("F1").isPresent());
        assertTrue(mdRepo.findById(11L).isPresent());

        JdbcTraceRepository traceRepo = new JdbcTraceRepository(jdbc);
        JdbcOracleEventRepository oracleRepo = new JdbcOracleEventRepository(jdbc);
        JdbcReplayAuditRepository replayRepo = new JdbcReplayAuditRepository(jdbc);

        PricingRequest req = sampleRequest("UNIT-JDBC-1", 11L);
        PricingEngine.PricingOutcome outcome = PricingEngine.price(req, CalendarRegistry.defaultRegistry());
        PricingTrace trace = TraceBuilder.build(req, outcome);
        traceRepo.saveIfAbsent(trace);

        ResultSet traceRs = mock(ResultSet.class);
        when(traceRs.getLong("snapshot_id")).thenReturn(11L);
        when(traceRs.wasNull()).thenReturn(false);
        when(traceRs.getString("input_hash")).thenReturn(trace.inputHash());
        when(traceRs.getString("engine_version")).thenReturn(trace.engineVersion());
        when(traceRs.getString("numeric_policy")).thenReturn("{}");
        when(traceRs.getString("request_canonical")).thenReturn(trace.requestCanonical());
        when(traceRs.getString("trace_canonical")).thenReturn(trace.traceCanonical());
        when(traceRs.getString("output_hash")).thenReturn(trace.outputHash());
        when(jdbc.query(anyString(), any(RowMapper.class), anyString())).thenAnswer(inv -> {
            RowMapper<TraceRepository.StoredTrace> rm = inv.getArgument(1);
            return List.of(rm.mapRow(traceRs, 0));
        });
        Optional<TraceRepository.StoredTrace> foundTrace = traceRepo.findByInputHash(trace.inputHash());
        assertTrue(foundTrace.isPresent());
        assertEquals(11L, foundTrace.get().snapshotId());

        oracleRepo.save(trace.inputHash(), new OracleResult(
                OracleVerdict.AGREE,
                new BigDecimal("0.04"),
                new BigDecimal("100.00"),
                Tier.EXACT,
                SolveResult.success(new BigDecimal("0.04"), 3),
                SolveResult.success(new BigDecimal("0.04"), 6),
                BigDecimal.ZERO,
                false));
        replayRepo.save(trace.inputHash(), new ReplayVerifier.ReplayResult(
                ReplayOutcome.MATCH, trace.outputHash(), trace.outputHash(), trace.engineVersion(), "$"));
        replayRepo.save(null, new ReplayVerifier.ReplayResult(
                ReplayOutcome.MATCH, trace.outputHash(), trace.outputHash(), trace.engineVersion(), "$"));
    }
}
