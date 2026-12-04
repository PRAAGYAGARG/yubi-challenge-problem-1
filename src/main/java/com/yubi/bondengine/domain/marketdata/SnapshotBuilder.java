package com.yubi.bondengine.domain.marketdata;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.trace.CanonicalJson;
import com.yubi.bondengine.domain.trace.JsonValue;
import com.yubi.bondengine.domain.trace.Sha256;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Pure snapshot state transition builder implementing Section 6.8 and 10.5 #3.
 */
public final class SnapshotBuilder {

    public static final int MAX_DEMAND_OBS_PER_INSTRUMENT = 10_000;

    private SnapshotBuilder() {
    }

    public static MarketDataSnapshot applyCommit(
            MarketDataSnapshot previous,
            String feedId,
            List<MarketEvent> bufferedEvents) {
        if (bufferedEvents == null || bufferedEvents.isEmpty()) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Empty snapshot commit batch");
        }
        MarketEvent last = bufferedEvents.get(bufferedEvents.size() - 1);
        if (last.type() != MarketEvent.EventType.SNAPSHOT_COMMIT || last.asOfDate() == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Last event must be SNAPSHOT_COMMIT with asOfDate");
        }

        // Mutable working state seeded from previous snapshot
        Map<String, String> curveCurrencies = new TreeMap<>();
        Map<String, TreeMap<BigDecimal, BigDecimal>> curvePoints = new TreeMap<>();
        Map<String, MarketDataSnapshot.BondQuote> quotes = new TreeMap<>();
        Map<String, List<MarketDataSnapshot.SnapshotDemandObs>> demandByInstrument = new TreeMap<>();

        if (previous != null) {
            for (ZeroCurve c : previous.curves().values()) {
                curveCurrencies.put(c.curveId(), c.currency());
                TreeMap<BigDecimal, BigDecimal> pts = new TreeMap<>(BigDecimal::compareTo);
                for (CurvePoint p : c.points()) {
                    pts.put(p.tenorYears(), p.zeroRate());
                }
                curvePoints.put(c.curveId(), pts);
            }
            for (MarketDataSnapshot.BondQuote q : previous.quotes()) {
                quotes.put(q.instrumentId(), q);
            }
            for (MarketDataSnapshot.SnapshotDemandObs d : previous.demandObservations()) {
                demandByInstrument.computeIfAbsent(d.instrumentId(), k -> new ArrayList<>()).add(d);
            }
        }

        for (MarketEvent ev : bufferedEvents) {
            switch (ev.type()) {
                case CURVE_POINT -> {
                    requireNonNull(ev.curveId(), "curveId");
                    requireNonNull(ev.currency(), "currency");
                    requireNonNull(ev.tenorYears(), "tenorYears");
                    requireNonNull(ev.zeroRate(), "zeroRate");
                    curveCurrencies.put(ev.curveId(), ev.currency());
                    curvePoints.computeIfAbsent(ev.curveId(), k -> new TreeMap<>(BigDecimal::compareTo))
                            .put(ev.tenorYears(), ev.zeroRate());
                }
                case BOND_QUOTE -> {
                    requireNonNull(ev.instrumentId(), "instrumentId");
                    quotes.put(ev.instrumentId(), new MarketDataSnapshot.BondQuote(
                            ev.instrumentId(), ev.bid(), ev.ask(), ev.cleanPrice(), ev.yield()));
                }
                case DEMAND_OBS -> {
                    requireNonNull(ev.instrumentId(), "instrumentId");
                    requireNonNull(ev.price(), "price");
                    requireNonNull(ev.quantity(), "quantity");
                    if (ev.price().compareTo(BigDecimal.ZERO) <= 0 || ev.quantity().compareTo(BigDecimal.ZERO) <= 0) {
                        throw new DomainException(ErrorCode.VALIDATION_ERROR, "DEMAND_OBS price/quantity must be > 0");
                    }
                    List<MarketDataSnapshot.SnapshotDemandObs> list =
                            demandByInstrument.computeIfAbsent(ev.instrumentId(), k -> new ArrayList<>());
                    list.add(new MarketDataSnapshot.SnapshotDemandObs(
                            ev.instrumentId(), ev.price(), ev.quantity(), ev.seq()));
                    if (list.size() > MAX_DEMAND_OBS_PER_INSTRUMENT) {
                        list.sort(Comparator.comparingLong(MarketDataSnapshot.SnapshotDemandObs::seq));
                        while (list.size() > MAX_DEMAND_OBS_PER_INSTRUMENT) {
                            list.remove(0);
                        }
                    }
                }
                case SNAPSHOT_COMMIT -> {
                    // Commit boundary
                }
            }
        }

        Map<String, ZeroCurve> curves = new LinkedHashMap<>();
        for (Map.Entry<String, TreeMap<BigDecimal, BigDecimal>> entry : curvePoints.entrySet()) {
            String cid = entry.getKey();
            List<CurvePoint> pts = new ArrayList<>(entry.getValue().size());
            for (Map.Entry<BigDecimal, BigDecimal> pt : entry.getValue().entrySet()) {
                pts.add(new CurvePoint(pt.getKey(), pt.getValue()));
            }
            curves.put(cid, new ZeroCurve(cid, curveCurrencies.get(cid), pts));
        }

        List<MarketDataSnapshot.BondQuote> sortedQuotes = new ArrayList<>(quotes.values());
        List<MarketDataSnapshot.SnapshotDemandObs> sortedDemand = new ArrayList<>();
        for (List<MarketDataSnapshot.SnapshotDemandObs> list : demandByInstrument.values()) {
            sortedDemand.addAll(list);
        }
        sortedDemand.sort(Comparator
                .comparing(MarketDataSnapshot.SnapshotDemandObs::instrumentId)
                .thenComparing(MarketDataSnapshot.SnapshotDemandObs::price)
                .thenComparing(MarketDataSnapshot.SnapshotDemandObs::quantity)
                .thenComparingLong(MarketDataSnapshot.SnapshotDemandObs::seq));

        String canonical = canonicalise(last.asOfDate(), curves, sortedQuotes, sortedDemand);
        String contentHash = Sha256.hex(canonical);
        return new MarketDataSnapshot(
                null,
                feedId,
                last.seq(),
                last.asOfDate(),
                curves,
                sortedQuotes,
                sortedDemand,
                canonical,
                contentHash);
    }

    private static String canonicalise(
            LocalDate asOfDate,
            Map<String, ZeroCurve> curves,
            List<MarketDataSnapshot.BondQuote> quotes,
            List<MarketDataSnapshot.SnapshotDemandObs> demand) {
        List<JsonValue> curveArr = new ArrayList<>(curves.size());
        for (ZeroCurve c : curves.values()) {
            List<JsonValue> ptArr = new ArrayList<>(c.points().size());
            for (CurvePoint p : c.points()) {
                ptArr.add(JsonValue.objectBuilder()
                        .putDecimal("tenorYears", p.tenorYears())
                        .putDecimal("zeroRate", p.zeroRate())
                        .build());
            }
            curveArr.add(JsonValue.objectBuilder()
                    .putString("curveId", c.curveId())
                    .putString("currency", c.currency())
                    .put("points", new JsonValue.JsonArray(ptArr))
                    .build());
        }

        List<JsonValue> quoteArr = new ArrayList<>(quotes.size());
        for (MarketDataSnapshot.BondQuote q : quotes) {
            quoteArr.add(JsonValue.objectBuilder()
                    .putString("instrumentId", q.instrumentId())
                    .putDecimal("bid", q.bid())
                    .putDecimal("ask", q.ask())
                    .putDecimal("cleanPrice", q.cleanPrice())
                    .putDecimal("yield", q.yield())
                    .build());
        }

        List<JsonValue> demandArr = new ArrayList<>(demand.size());
        for (MarketDataSnapshot.SnapshotDemandObs d : demand) {
            demandArr.add(JsonValue.objectBuilder()
                    .putString("instrumentId", d.instrumentId())
                    .putDecimal("price", d.price())
                    .putDecimal("quantity", d.quantity())
                    .build());
        }

        JsonValue root = JsonValue.objectBuilder()
                .putString("asOfDate", asOfDate.toString())
                .put("curves", new JsonValue.JsonArray(curveArr))
                .put("quotes", new JsonValue.JsonArray(quoteArr))
                .put("demand", new JsonValue.JsonArray(demandArr))
                .build();
        return CanonicalJson.write(root);
    }

    private static void requireNonNull(Object v, String field) {
        if (v == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Missing required event field: " + field, field);
        }
    }
}
