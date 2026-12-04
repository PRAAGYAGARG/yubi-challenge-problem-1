package com.yubi.bondengine.adapter.out.jdbc;

import com.yubi.bondengine.application.port.out.ReplayAuditRepository;
import com.yubi.bondengine.domain.trace.ReplayVerifier;
import java.sql.Types;
import java.util.Objects;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL-backed replay verification audit repository (Section 10.2).
 */
@Repository
@Profile({"stack", "integration"})
public class JdbcReplayAuditRepository implements ReplayAuditRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcReplayAuditRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate");
    }

    @Override
    public void save(String inputHash, ReplayVerifier.ReplayResult result) {
        Objects.requireNonNull(result, "result");
        if (inputHash == null || inputHash.isBlank()) {
            return;
        }
        jdbcTemplate.update(
                "INSERT INTO replay_audit "
                        + "(input_hash, outcome, expected_output_hash, actual_output_hash, engine_version) "
                        + "SELECT input_hash, ?, ?, ?, ? FROM pricing_trace WHERE input_hash = ?",
                new Object[]{
                        result.outcome().name(),
                        result.expectedOutputHash(),
                        result.actualOutputHash(),
                        result.engineVersion() != null ? result.engineVersion() : "UNKNOWN",
                        inputHash
                },
                new int[]{
                        Types.VARCHAR,
                        Types.CHAR,
                        Types.CHAR,
                        Types.VARCHAR,
                        Types.CHAR
                });
    }
}
