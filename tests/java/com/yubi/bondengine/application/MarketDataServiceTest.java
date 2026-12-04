package com.yubi.bondengine.application;

import com.yubi.bondengine.adapter.out.memory.InMemoryEventBus;
import com.yubi.bondengine.adapter.out.memory.InMemoryFeedCursorRepository;
import com.yubi.bondengine.adapter.out.memory.InMemoryMarketDataRepository;
import com.yubi.bondengine.domain.marketdata.MarketDataSnapshot;
import com.yubi.bondengine.domain.marketdata.MarketEvent;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Market-data ingestion invariants: duplicate skip, gap -> DLQ + metric, crash/restart replay (INV-17).
 */
class MarketDataServiceTest {

    @Test
    void duplicateIgnoredGapDlqdAndReplayFromEmptyStateProducesIdenticalHashes() {
        InMemoryFeedCursorRepository cursorRepo = new InMemoryFeedCursorRepository();
        InMemoryMarketDataRepository mdRepo = new InMemoryMarketDataRepository(cursorRepo);
        InMemoryEventBus bus = new InMemoryEventBus();
        SimpleMeterRegistry metrics = new SimpleMeterRegistry();
        MarketDataService service = new MarketDataService(mdRepo, cursorRepo, bus::publishDlq, metrics);

        List<MarketEvent> commit1 = List.of(
                MarketEvent.curvePoint("e1", "SIM-1", 1, "t1", "INR-GSEC", "INR",
                        new BigDecimal("1"), new BigDecimal("0.06")),
                MarketEvent.curvePoint("e2", "SIM-1", 2, "t2", "INR-GSEC", "INR",
                        new BigDecimal("5"), new BigDecimal("0.065")),
                MarketEvent.snapshotCommit("e3", "SIM-1", 3, "t3", LocalDate.of(2026, 12, 4))
        );
        service.onEvents(commit1);
        MarketDataSnapshot snap1 = mdRepo.findLatest("SIM-1").orElseThrow();
        assertThat(cursorRepo.getLastSeq("SIM-1")).isEqualTo(3L);

        // Duplicate events are skipped without creating a new snapshot
        service.onEvents(commit1);
        assertThat(mdRepo.findLatest("SIM-1").orElseThrow().snapshotId()).isEqualTo(snap1.snapshotId());

        // Gap: buffered seq=4 then seq=6 (missing 5) -> buffer discarded, DLQ published, metric incremented
        service.onEvents(List.of(
                MarketEvent.curvePoint("e4", "SIM-1", 4, "t4", "INR-GSEC", "INR",
                        new BigDecimal("10"), new BigDecimal("0.07")),
                MarketEvent.curvePoint("e6", "SIM-1", 6, "t6", "INR-GSEC", "INR",
                        new BigDecimal("15"), new BigDecimal("0.072"))
        ));
        assertThat(bus.dlqRecords()).hasSize(1);
        assertThat(bus.dlqRecords().get(0).events()).hasSize(2);
        assertThat(metrics.counter("market_data_gap_total").count()).isEqualTo(1.0);
        assertThat(cursorRepo.getLastSeq("SIM-1")).isEqualTo(3L);
        assertThat(mdRepo.findLatest("SIM-1").orElseThrow().contentHash()).isEqualTo(snap1.contentHash());

        // Simulate restart with empty in-memory buffers + replay of same commit1 log -> identical hash
        InMemoryFeedCursorRepository freshCursor = new InMemoryFeedCursorRepository();
        InMemoryMarketDataRepository freshRepo = new InMemoryMarketDataRepository(freshCursor);
        MarketDataService freshService = new MarketDataService(freshRepo, freshCursor, bus::publishDlq, metrics);
        freshService.onEvents(commit1);
        assertThat(freshRepo.findLatest("SIM-1").orElseThrow().contentHash()).isEqualTo(snap1.contentHash());
    }
}
