package com.yubi.bondengine.domain.marketdata;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Deterministic market-data event envelope parsed from Kafka or the in-memory bus (Section 10.3).
 */
public record MarketEvent(
        int schemaVersion,
        String eventId,
        String feedId,
        long seq,
        EventType type,
        String eventTime,
        String curveId,
        String currency,
        BigDecimal tenorYears,
        BigDecimal zeroRate,
        String instrumentId,
        BigDecimal bid,
        BigDecimal ask,
        BigDecimal cleanPrice,
        BigDecimal yield,
        BigDecimal price,
        BigDecimal quantity,
        LocalDate asOfDate) {

    public MarketEvent {
        Objects.requireNonNull(feedId, "feedId");
        Objects.requireNonNull(type, "type");
        if (seq < 1) {
            throw new IllegalArgumentException("seq must be >= 1");
        }
    }

    public enum EventType {
        CURVE_POINT,
        BOND_QUOTE,
        DEMAND_OBS,
        SNAPSHOT_COMMIT
    }

    public static MarketEvent curvePoint(
            String eventId, String feedId, long seq, String eventTime,
            String curveId, String currency, BigDecimal tenorYears, BigDecimal zeroRate) {
        return new MarketEvent(1, eventId, feedId, seq, EventType.CURVE_POINT, eventTime,
                curveId, currency, tenorYears, zeroRate, null, null, null, null, null, null, null, null);
    }

    public static MarketEvent bondQuote(
            String eventId, String feedId, long seq, String eventTime,
            String instrumentId, BigDecimal bid, BigDecimal ask, BigDecimal cleanPrice, BigDecimal yield) {
        return new MarketEvent(1, eventId, feedId, seq, EventType.BOND_QUOTE, eventTime,
                null, null, null, null, instrumentId, bid, ask, cleanPrice, yield, null, null, null);
    }

    public static MarketEvent demandObs(
            String eventId, String feedId, long seq, String eventTime,
            String instrumentId, BigDecimal price, BigDecimal quantity) {
        return new MarketEvent(1, eventId, feedId, seq, EventType.DEMAND_OBS, eventTime,
                null, null, null, null, instrumentId, null, null, null, null, price, quantity, null);
    }

    public static MarketEvent snapshotCommit(
            String eventId, String feedId, long seq, String eventTime, LocalDate asOfDate) {
        return new MarketEvent(1, eventId, feedId, seq, EventType.SNAPSHOT_COMMIT, eventTime,
                null, null, null, null, null, null, null, null, null, null, null, asOfDate);
    }
}
