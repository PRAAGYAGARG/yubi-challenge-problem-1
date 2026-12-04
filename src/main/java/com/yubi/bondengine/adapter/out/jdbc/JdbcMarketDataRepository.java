package com.yubi.bondengine.adapter.out.jdbc;

import com.yubi.bondengine.application.port.out.MarketDataRepository;
import com.yubi.bondengine.domain.marketdata.CurvePoint;
import com.yubi.bondengine.domain.marketdata.MarketDataSnapshot;
import com.yubi.bondengine.domain.marketdata.ZeroCurve;
import com.yubi.bondengine.domain.trace.CanonicalJsonParser;
import com.yubi.bondengine.domain.trace.JsonValue;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL-backed versioned market-data snapshot & cursor repository (Section 10.2, 10.5).
 */
@Repository
@Profile({"stack", "integration"})
public class JdbcMarketDataRepository implements MarketDataRepository {

    private static final String SELECT_COLS =
            "SELECT snapshot_id, feed_id, feed_seq_to, as_of_date, content_canonical, content_hash FROM market_data_snapshot ";

    private final JdbcTemplate jdbcTemplate;

    public JdbcMarketDataRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate");
    }

    @Override
    public MarketDataSnapshot saveSnapshotAndAdvanceCursor(MarketDataSnapshot snapshot, long commitSeq) {
        Objects.requireNonNull(snapshot, "snapshot");
        jdbcTemplate.update(
                "INSERT INTO market_data_snapshot (feed_id, feed_seq_to, as_of_date, content_canonical, content_hash) "
                        + "VALUES (?, ?, ?, ?, ?) ON CONFLICT (feed_id, feed_seq_to) DO NOTHING",
                snapshot.feedId(),
                commitSeq,
                Date.valueOf(snapshot.asOfDate()),
                snapshot.contentCanonical(),
                snapshot.contentHash());

        jdbcTemplate.update(
                "INSERT INTO feed_cursor (feed_id, last_seq) VALUES (?, ?) "
                        + "ON CONFLICT (feed_id) DO UPDATE SET last_seq = GREATEST(feed_cursor.last_seq, EXCLUDED.last_seq), "
                        + "updated_at = now()",
                snapshot.feedId(),
                commitSeq);

        List<MarketDataSnapshot> persisted = jdbcTemplate.query(
                SELECT_COLS + "WHERE feed_id = ? AND feed_seq_to = ?",
                this::mapRow,
                snapshot.feedId(),
                commitSeq);
        if (persisted.isEmpty()) {
            throw new IllegalStateException("Failed to fetch persisted snapshot for feed "
                    + snapshot.feedId() + " seq " + commitSeq);
        }
        return persisted.get(0);
    }

    @Override
    public Optional<MarketDataSnapshot> findLatest(String feedId) {
        Objects.requireNonNull(feedId, "feedId");
        List<MarketDataSnapshot> rows = jdbcTemplate.query(
                SELECT_COLS + "WHERE feed_id = ? ORDER BY snapshot_id DESC LIMIT 1",
                this::mapRow,
                feedId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public Optional<MarketDataSnapshot> findById(long snapshotId) {
        List<MarketDataSnapshot> rows = jdbcTemplate.query(
                SELECT_COLS + "WHERE snapshot_id = ?",
                this::mapRow,
                snapshotId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    private MarketDataSnapshot mapRow(ResultSet rs, int rowNum) throws SQLException {
        long snapshotId = rs.getLong("snapshot_id");
        String feedId = rs.getString("feed_id");
        long feedSeqTo = rs.getLong("feed_seq_to");
        LocalDate asOfDate = rs.getDate("as_of_date").toLocalDate();
        String contentCanonical = rs.getString("content_canonical");
        String contentHash = rs.getString("content_hash").trim();

        JsonValue rootVal = CanonicalJsonParser.parse(contentCanonical);
        if (!(rootVal instanceof JsonValue.JsonObject root)) {
            throw new IllegalStateException("Snapshot canonical content is not a JSON object");
        }
        Map<String, ZeroCurve> curves = parseCurves(root.get("curves"));
        List<MarketDataSnapshot.BondQuote> quotes = parseQuotes(root.get("quotes"));
        List<MarketDataSnapshot.SnapshotDemandObs> demand = parseDemand(root.get("demand"));

        return new MarketDataSnapshot(
                snapshotId,
                feedId,
                feedSeqTo,
                asOfDate,
                curves,
                quotes,
                demand,
                contentCanonical,
                contentHash);
    }

    private static Map<String, ZeroCurve> parseCurves(JsonValue value) {
        Map<String, ZeroCurve> curves = new LinkedHashMap<>();
        if (!(value instanceof JsonValue.JsonArray arr)) {
            return curves;
        }
        for (JsonValue item : arr.elements()) {
            JsonValue.JsonObject obj = (JsonValue.JsonObject) item;
            String curveId = str(obj.get("curveId"));
            String currency = str(obj.get("currency"));
            List<CurvePoint> points = new ArrayList<>();
            if (obj.get("points") instanceof JsonValue.JsonArray ptArr) {
                for (JsonValue ptItem : ptArr.elements()) {
                    JsonValue.JsonObject ptObj = (JsonValue.JsonObject) ptItem;
                    points.add(new CurvePoint(dec(ptObj.get("tenorYears")), dec(ptObj.get("zeroRate"))));
                }
            }
            curves.put(curveId, new ZeroCurve(curveId, currency, points));
        }
        return curves;
    }

    private static List<MarketDataSnapshot.BondQuote> parseQuotes(JsonValue value) {
        List<MarketDataSnapshot.BondQuote> quotes = new ArrayList<>();
        if (!(value instanceof JsonValue.JsonArray arr)) {
            return quotes;
        }
        for (JsonValue item : arr.elements()) {
            JsonValue.JsonObject obj = (JsonValue.JsonObject) item;
            quotes.add(new MarketDataSnapshot.BondQuote(
                    str(obj.get("instrumentId")),
                    optDec(obj.get("bid")),
                    optDec(obj.get("ask")),
                    optDec(obj.get("cleanPrice")),
                    optDec(obj.get("yield"))));
        }
        return quotes;
    }

    private static List<MarketDataSnapshot.SnapshotDemandObs> parseDemand(JsonValue value) {
        List<MarketDataSnapshot.SnapshotDemandObs> demand = new ArrayList<>();
        if (!(value instanceof JsonValue.JsonArray arr)) {
            return demand;
        }
        long idx = 0L;
        for (JsonValue item : arr.elements()) {
            JsonValue.JsonObject obj = (JsonValue.JsonObject) item;
            demand.add(new MarketDataSnapshot.SnapshotDemandObs(
                    str(obj.get("instrumentId")),
                    dec(obj.get("price")),
                    dec(obj.get("quantity")),
                    idx++));
        }
        return demand;
    }

    private static String str(JsonValue value) {
        if (value instanceof JsonValue.JsonString s) {
            return s.value();
        }
        throw new IllegalStateException("Expected string JSON field, got " + value);
    }

    private static BigDecimal dec(JsonValue value) {
        return new BigDecimal(str(value));
    }

    private static BigDecimal optDec(JsonValue value) {
        if (value == null || value instanceof JsonValue.JsonNull) {
            return null;
        }
        if (value instanceof JsonValue.JsonString s) {
            return new BigDecimal(s.value());
        }
        return null;
    }
}
