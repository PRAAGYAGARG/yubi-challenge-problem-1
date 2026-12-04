package com.yubi.bondengine.domain.solver;

/**
 * Dual-solver oracle comparison verdicts (Section 8.4).
 */
public enum OracleVerdict {
    AGREE,
    NEWTON_FAILED_BRENT_USED,
    DIVERGED,
    BOTH_FAILED,
    SKIPPED
}
