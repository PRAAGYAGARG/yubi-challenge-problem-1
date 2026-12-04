package com.yubi.bondengine.domain.trace;

import java.util.Objects;

/**
 * Immutable content-addressed pricing trace (Section 7.4, 7.5).
 */
public record PricingTrace(
        String inputHash,
        String engineVersion,
        String outputHash,
        String traceHash,
        String requestCanonical,
        String traceCanonical,
        JsonValue.JsonObject traceJson,
        JsonValue.JsonObject resultJson) {

    public PricingTrace {
        Objects.requireNonNull(inputHash, "inputHash");
        Objects.requireNonNull(engineVersion, "engineVersion");
        Objects.requireNonNull(outputHash, "outputHash");
        Objects.requireNonNull(traceHash, "traceHash");
        Objects.requireNonNull(requestCanonical, "requestCanonical");
        Objects.requireNonNull(traceCanonical, "traceCanonical");
        Objects.requireNonNull(traceJson, "traceJson");
        Objects.requireNonNull(resultJson, "resultJson");
    }
}
