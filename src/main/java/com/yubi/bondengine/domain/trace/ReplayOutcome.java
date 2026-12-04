package com.yubi.bondengine.domain.trace;

/**
 * Deterministic replay verification outcomes.
 */
public enum ReplayOutcome {
    MATCH,
    ENGINE_VERSION_MISMATCH,
    MISMATCH,
    STORED_RECORD_CORRUPT,
    NOT_FOUND
}
