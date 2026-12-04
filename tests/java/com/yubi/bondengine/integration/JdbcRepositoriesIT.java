package com.yubi.bondengine.integration;

import com.yubi.bondengine.application.PricingService;
import com.yubi.bondengine.application.ReplayService;
import com.yubi.bondengine.application.RequestNormaliser;
import com.yubi.bondengine.application.port.out.FeedCursorRepository;
import com.yubi.bondengine.application.port.out.MarketDataRepository;
import com.yubi.bondengine.application.port.out.TraceRepository;
import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.marketdata.MarketDataSnapshot;
import com.yubi.bondengine.domain.marketdata.MarketEvent;
import com.yubi.bondengine.domain.marketdata.SnapshotBuilder;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.PricingMode;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.Tier;
import com.yubi.bondengine.domain.solver.OracleMode;
import com.yubi.bondengine.domain.trace.ReplayOutcome;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("integration")
@ActiveProfiles("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class JdbcRepositoriesIT extends AbstractIntegrationTest {

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    MarketDataRepository marketDataRepository;

    @Autowired
    FeedCursorRepository feedCursorRepository;

    @Autowired
    TraceRepository traceRepository;

    @Autowired
    PricingService pricingService;

    @Autowired
    ReplayService replayService;

    @Test
    void flywayMigratesSchemaAndRepositoriesPersistIdempotently() {
        List<MarketEvent> commit1 = List.of(
                MarketEvent.curvePoint("e1", "IT-JDBC", 1L, "2026-12-04T09:00:00Z",
                        "INR-GSEC", "INR", new BigDecimal("1"), new BigDecimal("0.065")),
                MarketEvent.curvePoint("e2", "IT-JDBC", 2L, "2026-12-04T09:00:00Z",
                        "INR-GSEC", "INR", new BigDecimal("10"), new BigDecimal("0.072")),
                MarketEvent.snapshotCommit("e3", "IT-JDBC", 3L, "2026-12-04T09:00:00Z",
                        LocalDate.of(2026, 12, 4)));
        MarketDataSnapshot built = SnapshotBuilder.applyCommit(null, "IT-JDBC", commit1);

        MarketDataSnapshot saved1 = marketDataRepository.saveSnapshotAndAdvanceCursor(built, 3L);
        MarketDataSnapshot saved2 = marketDataRepository.saveSnapshotAndAdvanceCursor(built, 3L);

        assertNotNull(saved1.snapshotId());
        assertEquals(saved1.snapshotId(), saved2.snapshotId());
        assertEquals(3L, feedCursorRepository.getLastSeq("IT-JDBC"));
        assertTrue(marketDataRepository.findById(saved1.snapshotId()).isPresent());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM market_data_snapshot WHERE feed_id = 'IT-JDBC'", Integer.class));

        RequestNormaliser.RawPricingInput g1 = new RequestNormaliser.RawPricingInput(
                new RequestNormaliser.RawTermSheet(
                        "EXCEL-PARITY-1", InstrumentType.FIXED, "USD", new BigDecimal("100"),
                        LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15),
                        Frequency.SEMI_ANNUAL,
                        List.of(new RateStep(LocalDate.of(2007, 11, 15), new BigDecimal("0.0575"))),
                        DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED, "WEEKENDS",
                        false, StubRule.NONE, List.of(), new BigDecimal("100"), null),
                LocalDate.of(2008, 2, 15),
                2,
                PricingMode.YIELD, new BigDecimal("0.065"), null, null, null, null, null, null,
                Tier.EXACT, OracleMode.ALWAYS, true, false);

        PricingService.PricedResult priced = pricingService.price(g1);
        assertTrue(priced.tracePersisted());

        traceRepository.saveIfAbsent(priced.trace());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pricing_trace WHERE input_hash = ?",
                Integer.class, priced.trace().inputHash()));

        var replay = replayService.replayByHash(priced.trace().inputHash());
        assertEquals(ReplayOutcome.MATCH, replay.outcome());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM replay_audit WHERE input_hash = ? AND outcome = 'MATCH'",
                Integer.class, priced.trace().inputHash()));
    }
}
