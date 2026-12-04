package com.yubi.bondengine.application.port.out;

import com.yubi.bondengine.domain.solver.OracleResult;

/**
 * Outbound port for recording non-AGREE dual-solver oracle events.
 */
public interface OracleEventRepository {

    void save(String inputHash, OracleResult oracleResult);
}
