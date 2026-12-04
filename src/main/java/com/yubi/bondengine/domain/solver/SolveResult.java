package com.yubi.bondengine.domain.solver;

import java.math.BigDecimal;

/**
 * Individual solver output record; non-convergence is returned rather than thrown (Section 11.4, 13.4).
 */
public record SolveResult(
        boolean converged,
        BigDecimal root,
        int iterations,
        String failureReason) {

    public static SolveResult success(BigDecimal root, int iterations) {
        return new SolveResult(true, root, iterations, null);
    }

    public static SolveResult failure(int iterations, String reason) {
        return new SolveResult(false, null, iterations, reason);
    }
}
