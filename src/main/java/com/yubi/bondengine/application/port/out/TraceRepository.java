package com.yubi.bondengine.application.port.out;

import com.yubi.bondengine.domain.trace.PricingTrace;
import java.util.Optional;

/**
 * Outbound port for content-addressed trace persistence.
 */
public interface TraceRepository {

    void saveIfAbsent(PricingTrace trace);

    Optional<StoredTrace> findByInputHash(String inputHash);

    record StoredTrace(
            String inputHash,
            String engineVersion,
            String numericPolicy,
            String requestCanonical,
            String traceCanonical,
            String outputHash,
            Long snapshotId) {
    }
}
