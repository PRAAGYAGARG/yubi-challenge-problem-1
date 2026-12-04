package com.yubi.bondengine.domain.solver;

import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.pricing.Remaining;
import java.math.BigDecimal;

/**
 * Root-finding solver abstraction for yield-from-price (Section 6.7, 8.2).
 */
public interface YieldSolver {

    SolveResult solve(SolverContext context);

    record SolverContext(
            Remaining remaining,
            BigDecimal outstandingAtSettlement,
            BigDecimal targetDirtyPrice,
            BigDecimal initialGuess,
            NumericPolicy policy) {
    }
}
