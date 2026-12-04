package com.yubi.bondengine.domain.marketdata;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SnapshotBuilderTest {

    @Test
    void snapshotOverlayCanonicalisationAndHashAreDeterministic() {
        List<MarketEvent> batch1 = List.of(
                MarketEvent.curvePoint("e1", "F1", 1, "2026-12-04T09:00:00Z",
                        "INR-GSEC", "INR", new BigDecimal("5"), new BigDecimal("0.0650")),
                MarketEvent.curvePoint("e2", "F1", 2, "2026-12-04T09:00:01Z",
                        "INR-GSEC", "INR", new BigDecimal("1"), new BigDecimal("0.060")),
                MarketEvent.bondQuote("e3", "F1", 3, "2026-12-04T09:00:02Z",
                        "BOND-1", new BigDecimal("99.1"), new BigDecimal("99.3"),
                        new BigDecimal("99.2"), new BigDecimal("0.061")),
                MarketEvent.demandObs("e4", "F1", 4, "2026-12-04T09:00:03Z",
                        "BOND-1", new BigDecimal("99.2"), new BigDecimal("500000")),
                MarketEvent.snapshotCommit("e5", "F1", 5, "2026-12-04T09:00:04Z", LocalDate.of(2026, 12, 4))
        );
        MarketDataSnapshot snap1 = SnapshotBuilder.applyCommit(null, "F1", batch1).withSnapshotId(1L);
        assertThat(snap1.snapshotId()).isEqualTo(1L);
        assertThat(snap1.curves().get("INR-GSEC").points()).hasSize(2);
        assertThat(snap1.quotes()).hasSize(1);
        assertThat(snap1.demandObservations()).hasSize(1);

        // Same values with different eventTime / eventId / trailing zeros produce identical contentHash
        List<MarketEvent> batch1Alt = List.of(
                MarketEvent.curvePoint("x1", "F1", 1, "2026-12-04T12:00:00Z",
                        "INR-GSEC", "INR", new BigDecimal("1.00"), new BigDecimal("0.06")),
                MarketEvent.curvePoint("x2", "F1", 2, "2026-12-04T12:00:01Z",
                        "INR-GSEC", "INR", new BigDecimal("5.0"), new BigDecimal("0.065")),
                MarketEvent.bondQuote("x3", "F1", 3, "2026-12-04T12:00:02Z",
                        "BOND-1", new BigDecimal("99.10"), new BigDecimal("99.30"),
                        new BigDecimal("99.20"), new BigDecimal("0.0610")),
                MarketEvent.demandObs("x4", "F1", 4, "2026-12-04T12:00:03Z",
                        "BOND-1", new BigDecimal("99.20"), new BigDecimal("500000.0")),
                MarketEvent.snapshotCommit("x5", "F1", 5, "2026-12-04T12:00:04Z", LocalDate.of(2026, 12, 4))
        );
        MarketDataSnapshot snap1Alt = SnapshotBuilder.applyCommit(null, "F1", batch1Alt);
        assertThat(snap1Alt.contentHash()).isEqualTo(snap1.contentHash());

        // Incremental overlay updates existing curve point and quote
        List<MarketEvent> batch2 = List.of(
                MarketEvent.curvePoint("e6", "F1", 6, "2026-12-04T09:05:00Z",
                        "INR-GSEC", "INR", new BigDecimal("5"), new BigDecimal("0.068")),
                MarketEvent.snapshotCommit("e7", "F1", 7, "2026-12-04T09:05:01Z", LocalDate.of(2026, 12, 4))
        );
        MarketDataSnapshot snap2 = SnapshotBuilder.applyCommit(snap1, "F1", batch2);
        assertThat(snap2.curves().get("INR-GSEC").points().get(1).zeroRate()).isEqualByComparingTo("0.068");
        assertThat(snap2.contentHash()).isNotEqualTo(snap1.contentHash());
    }

    @Test
    void rejectsInvalidCommitBatchesAndNegativeDemand() {
        assertThatThrownBy(() -> SnapshotBuilder.applyCommit(null, "F1", List.of()))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        assertThatThrownBy(() -> SnapshotBuilder.applyCommit(null, "F1", List.of(
                MarketEvent.curvePoint("e1", "F1", 1, "t", "C1", "USD", BigDecimal.ONE, BigDecimal.ZERO))))
                .isInstanceOf(DomainException.class);

        assertThatThrownBy(() -> SnapshotBuilder.applyCommit(null, "F1", List.of(
                MarketEvent.demandObs("e1", "F1", 1, "t", "B1", BigDecimal.ZERO, BigDecimal.TEN),
                MarketEvent.snapshotCommit("e2", "F1", 2, "t", LocalDate.of(2026, 12, 4)))))
                .isInstanceOf(DomainException.class);
    }
}
