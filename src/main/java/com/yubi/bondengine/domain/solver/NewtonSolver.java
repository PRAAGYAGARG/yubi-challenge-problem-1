package com.yubi.bondengine.domain.solver;

import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.pricing.FastKernel;
import java.math.BigDecimal;

/**
 * Primary safeguarded Newton-Raphson yield solver on the FAST kernel (Section 6.7, 8.2).
 */
public final class NewtonSolver implements YieldSolver {

    public static final int MAX_ITERATIONS = 100;

    @Override
    public SolveResult solve(SolverContext ctx) {
        NumericPolicy policy = ctx.policy();
        double yLo = policy.yLo().doubleValue();
        double yHi = policy.yHi().doubleValue();
        double priceTol = policy.priceTol().doubleValue();
        double yTol = policy.yieldTol().doubleValue();
        double target = ctx.targetDirtyPrice().doubleValue();

        FastKernel.Prepared prepared = FastKernel.prepare(ctx.remaining(), ctx.outstandingAtSettlement());
        double minBound = yLo + 1e-6;
        double maxBound = yHi - 1e-6;
        double guess = ctx.initialGuess() != null ? ctx.initialGuess().doubleValue() : 0.05;
        double y = Math.max(minBound, Math.min(maxBound, guess));

        for (int iter = 1; iter <= MAX_ITERATIONS; iter++) {
            FastKernel.FastResult eval = prepared.evaluateDirtyPrice(y);
            if (!eval.valid()) {
                return SolveResult.failure(iter, "INVALID_DOMAIN");
            }
            double f = eval.dirtyPrice() - target;
            if (Math.abs(f) <= priceTol) {
                return SolveResult.success(new BigDecimal(Double.toString(y)), iter);
            }
            double fp = eval.dPdy();
            if (fp == 0.0 || Double.isNaN(fp) || Double.isInfinite(fp)) {
                return SolveResult.failure(iter, "ZERO_DERIVATIVE");
            }
            double yNext = y - f / fp;
            boolean safeguarded = false;
            if (Double.isNaN(yNext) || Double.isInfinite(yNext) || yNext <= yLo + 1e-9 || yNext >= yHi) {
                double edge = (Double.isNaN(yNext) || yNext <= yLo + 1e-9) ? yLo : yHi;
                yNext = (y + edge) * 0.5;
                safeguarded = true;
            }
            if (!safeguarded && Math.abs(yNext - y) <= yTol) {
                return SolveResult.success(new BigDecimal(Double.toString(yNext)), iter);
            }
            y = yNext;
        }
        return SolveResult.failure(MAX_ITERATIONS, "NEWTON_NOT_CONVERGED");
    }
}
