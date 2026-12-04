package com.yubi.bondengine.domain.solver;

import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.pricing.ExactKernel;
import com.yubi.bondengine.domain.pricing.Kernel;
import com.yubi.bondengine.domain.pricing.Remaining;
import java.math.BigDecimal;
import java.math.MathContext;

/**
 * Verifier Brent-Dekker bracketed yield solver on the EXACT kernel (Section 6.7, 8.2).
 */
public final class BrentSolver implements YieldSolver {

    public static final int MAX_ITERATIONS = 200;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final double EPS = 2.220446049250313e-16;

    @Override
    public SolveResult solve(SolverContext ctx) {
        NumericPolicy policy = ctx.policy();
        double a = policy.yLo().doubleValue();
        double b = policy.yHi().doubleValue();
        double xTol = policy.brentXTol().doubleValue();
        MathContext mc = policy.mathContext();

        double fa = evalF(ctx.remaining(), ctx.outstandingAtSettlement(), ctx.targetDirtyPrice(), a, mc);
        if (Double.isNaN(fa)) {
            return SolveResult.failure(0, "BRACKET_INVALID_LO");
        }
        if (fa == 0.0) {
            return SolveResult.success(new BigDecimal(a), 1);
        }
        double fb = evalF(ctx.remaining(), ctx.outstandingAtSettlement(), ctx.targetDirtyPrice(), b, mc);
        if (Double.isNaN(fb)) {
            return SolveResult.failure(0, "BRACKET_INVALID_HI");
        }
        if (fb == 0.0) {
            return SolveResult.success(new BigDecimal(b), 1);
        }
        if (fa * fb > 0.0) {
            return SolveResult.failure(0, "NOT_BRACKETED");
        }

        double c = a;
        double fc = fa;
        double d = b - a;
        double e = d;

        for (int iter = 1; iter <= MAX_ITERATIONS; iter++) {
            if ((fb > 0.0 && fc > 0.0) || (fb < 0.0 && fc < 0.0)) {
                c = a;
                fc = fa;
                d = b - a;
                e = d;
            }
            if (Math.abs(fc) < Math.abs(fb)) {
                a = b;
                b = c;
                c = a;
                fa = fb;
                fb = fc;
                fc = fa;
            }

            double tol1 = 2.0 * EPS * Math.abs(b) + 0.5 * xTol;
            double xm = 0.5 * (c - b);
            if (Math.abs(xm) <= tol1 || fb == 0.0) {
                return SolveResult.success(new BigDecimal(b), iter);
            }

            if (Math.abs(e) >= tol1 && Math.abs(fa) > Math.abs(fb)) {
                double s = fb / fa;
                double p;
                double q;
                if (a == c) {
                    p = 2.0 * xm * s;
                    q = 1.0 - s;
                } else {
                    q = fa / fc;
                    double r = fb / fc;
                    p = s * (2.0 * xm * q * (q - r) - (b - a) * (r - 1.0));
                    q = (q - 1.0) * (r - 1.0) * (s - 1.0);
                }
                if (p > 0.0) {
                    q = -q;
                }
                p = Math.abs(p);
                double min1 = 3.0 * xm * q - Math.abs(tol1 * q);
                double min2 = Math.abs(e * q);
                if (2.0 * p < Math.min(min1, min2)) {
                    e = d;
                    d = p / q;
                } else {
                    d = xm;
                    e = d;
                }
            } else {
                d = xm;
                e = d;
            }

            a = b;
            fa = fb;
            if (Math.abs(d) > tol1) {
                b += d;
            } else {
                b += Math.copySign(tol1, xm);
            }
            fb = evalF(ctx.remaining(), ctx.outstandingAtSettlement(), ctx.targetDirtyPrice(), b, mc);
            if (Double.isNaN(fb)) {
                return SolveResult.failure(iter, "EVAL_INVALID");
            }
        }
        return SolveResult.failure(MAX_ITERATIONS, "BRENT_NOT_CONVERGED");
    }

    private static double evalF(
            Remaining remaining,
            BigDecimal outstanding,
            BigDecimal targetDirty,
            double yDouble,
            MathContext mc) {
        BigDecimal y = new BigDecimal(yDouble);
        int m = remaining.compoundingFrequency();
        BigDecimal onePlusYm = BigDecimal.ONE.add(y.divide(BigDecimal.valueOf(m), mc), mc);
        if (onePlusYm.signum() <= 0) {
            return Double.NaN;
        }
        Kernel.Evaluation eval = ExactKernel.INSTANCE.evaluate(remaining, y, mc);
        BigDecimal dirtyPrice = HUNDRED.multiply(eval.dirtyValue(), mc).divide(outstanding, mc);
        return dirtyPrice.subtract(targetDirty, mc).doubleValue();
    }
}
