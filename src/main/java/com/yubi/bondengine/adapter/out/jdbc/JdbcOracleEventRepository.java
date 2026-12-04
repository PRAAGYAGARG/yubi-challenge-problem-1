package com.yubi.bondengine.adapter.out.jdbc;

import com.yubi.bondengine.application.port.out.OracleEventRepository;
import com.yubi.bondengine.domain.solver.OracleResult;
import java.math.BigDecimal;
import java.sql.Types;
import java.util.Objects;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL-backed oracle discrepancy audit repository (Section 10.2).
 */
@Repository
@Profile({"stack", "integration"})
public class JdbcOracleEventRepository implements OracleEventRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcOracleEventRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate");
    }

    @Override
    public void save(String inputHash, OracleResult oracleResult) {
        Objects.requireNonNull(inputHash, "inputHash");
        Objects.requireNonNull(oracleResult, "oracleResult");
        BigDecimal newtonYield = oracleResult.newton() != null ? oracleResult.newton().root() : null;
        BigDecimal brentYield = oracleResult.brent() != null ? oracleResult.brent().root() : null;
        jdbcTemplate.update(
                "INSERT INTO oracle_event (input_hash, verdict, newton_yield, brent_yield, yield_gap) "
                        + "SELECT input_hash, ?, ?, ?, ? FROM pricing_trace WHERE input_hash = ?",
                new Object[]{
                        oracleResult.verdict().name(),
                        newtonYield,
                        brentYield,
                        oracleResult.yieldGap(),
                        inputHash
                },
                new int[]{
                        Types.VARCHAR,
                        Types.NUMERIC,
                        Types.NUMERIC,
                        Types.NUMERIC,
                        Types.CHAR
                });
    }
}
