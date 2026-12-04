package com.yubi.bondengine.adapter.out.jdbc;

import com.yubi.bondengine.application.port.out.TraceRepository;
import com.yubi.bondengine.domain.trace.CanonicalJson;
import com.yubi.bondengine.domain.trace.JsonValue;
import com.yubi.bondengine.domain.trace.PricingTrace;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL-backed idempotent content-addressed pricing trace repository (Section 10.2, 10.5).
 */
@Repository
@Profile({"stack", "integration"})
public class JdbcTraceRepository implements TraceRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcTraceRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate");
    }

    @Override
    public void saveIfAbsent(PricingTrace trace) {
        Objects.requireNonNull(trace, "trace");
        String numericPolicy = CanonicalJson.write(trace.traceJson().get("numericPolicy"));
        Long snapshotId = null;
        if (trace.traceJson().get("marketData") instanceof JsonValue.JsonObject md
                && md.get("snapshotId") instanceof JsonValue.JsonInteger sid) {
            snapshotId = sid.value();
        }
        jdbcTemplate.update(
                "INSERT INTO pricing_trace "
                        + "(input_hash, engine_version, numeric_policy, request_canonical, trace_canonical, output_hash, snapshot_id) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (input_hash) DO NOTHING",
                new Object[]{
                        trace.inputHash(),
                        trace.engineVersion(),
                        numericPolicy,
                        trace.requestCanonical(),
                        trace.traceCanonical(),
                        trace.outputHash(),
                        snapshotId
                },
                new int[]{
                        Types.CHAR,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.VARCHAR,
                        Types.CHAR,
                        Types.BIGINT
                });
    }

    @Override
    public Optional<StoredTrace> findByInputHash(String inputHash) {
        Objects.requireNonNull(inputHash, "inputHash");
        List<StoredTrace> rows = jdbcTemplate.query(
                "SELECT input_hash, engine_version, numeric_policy, request_canonical, trace_canonical, output_hash, snapshot_id "
                        + "FROM pricing_trace WHERE input_hash = ?",
                this::mapRow,
                inputHash);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    private StoredTrace mapRow(ResultSet rs, int rowNum) throws SQLException {
        long sidVal = rs.getLong("snapshot_id");
        Long snapshotId = rs.wasNull() ? null : sidVal;
        return new StoredTrace(
                rs.getString("input_hash").trim(),
                rs.getString("engine_version"),
                rs.getString("numeric_policy"),
                rs.getString("request_canonical"),
                rs.getString("trace_canonical"),
                rs.getString("output_hash").trim(),
                snapshotId);
    }
}
