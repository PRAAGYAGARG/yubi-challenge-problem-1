package com.yubi.bondengine.domain.marketdata;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable versioned market-data snapshot (Section 6.1, 6.8, 10.5).
 */
public record MarketDataSnapshot(
        Long snapshotId,
        String feedId,
        long feedSeqTo,
        LocalDate asOfDate,
        Map<String, ZeroCurve> curves,
        List<BondQuote> quotes,
        List<SnapshotDemandObs> demandObservations,
        String contentCanonical,
        String contentHash) {

    public MarketDataSnapshot {
        Objects.requireNonNull(feedId, "feedId");
        Objects.requireNonNull(asOfDate, "asOfDate");
        curves = Map.copyOf(Objects.requireNonNull(curves, "curves"));
        quotes = List.copyOf(Objects.requireNonNull(quotes, "quotes"));
        demandObservations = List.copyOf(Objects.requireNonNull(demandObservations, "demandObservations"));
        Objects.requireNonNull(contentCanonical, "contentCanonical");
        Objects.requireNonNull(contentHash, "contentHash");
    }

    public MarketDataSnapshot withSnapshotId(Long id) {
        return new MarketDataSnapshot(
                id, feedId, feedSeqTo, asOfDate, curves, quotes,
                demandObservations, contentCanonical, contentHash);
    }

    public record BondQuote(
            String instrumentId,
            BigDecimal bid,
            BigDecimal ask,
            BigDecimal cleanPrice,
            BigDecimal yield) {
    }

    public record SnapshotDemandObs(
            String instrumentId,
            BigDecimal price,
            BigDecimal quantity,
            long seq) {
    }
}
