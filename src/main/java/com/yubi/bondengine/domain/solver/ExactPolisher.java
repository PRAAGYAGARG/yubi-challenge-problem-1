package com.yubi.bondengine.domain.solver;

import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.Tier;
import com.yubi.bondengine.domain.pricing.ExactKernel;
import com.yubi.bondengine.domain.pricing.FastKernel;
import com.yubi.bondengine.domain.pricing.Kernel;
import com.yubi.bondengine.domain.pricing.Remaining;
import java.math.BigDecimal;
import java.math.MathContext;

/**
 * Performs up to 3 EXACT Newton polish steps and computes reported yield and residual.
 */
public final class ExactPolisher {

    public static final int MAX_POLISH_STEPS = 3;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal DY_TOL = new BigDecimal("1e-25");

    private ExactPolisher() {
    }

    public static PolishOutcome polishAndEvaluate(
            Remaining remaining,
            BigDecimal outstanding,
            BigDecimal targetDirtyPrice,
            BigDecimal candidateYield,
            NumericPolicy policy) {
        MathContext mc = policy.mathContext();
        if (policy.tier() == Tier.FAST) {
            BigDecimal roundedYield = candidateYield.setScale(policy.yieldScale(), policy.rounding());
            FastKernel.Prepared prepared = FastKernel.prepare(remaining, outstanding);
            FastKernel.FastResult fastRes = prepared.evaluateDirtyPrice(roundedYield.doubleValue());
            BigDecimal dirtyPrice = new BigDecimal(Double.toString(fastRes.dirtyPrice()));
            BigDecimal residualUnscaled = dirtyPrice.subtract(targetDirtyPrice, mc);
            BigDecimal residual = residualUnscaled.setScale(policy.priceScale(), policy.rounding());
            BigDecimal residualRaw = residualUnscaled.setScale(16, policy.rounding());
            Kernel.Evaluation eval = FastKernel.INSTANCE.evaluate(remaining, roundedYield, mc);
            return new PolishOutcome(roundedYield, residual, residualRaw, eval);
        }

        BigDecimal y = candidateYield;
        BigDecimal scale = HUNDRED.divide(outstanding, mc);
        for (int step = 0; step < MAX_POLISH_STEPS; step++) {
            Kernel.Evaluation eval = ExactKernel.INSTANCE.evaluate(remaining, y, mc);
            BigDecimal dirtyPrice = eval.dirtyValue().multiply(scale, mc);
            BigDecimal f = dirtyPrice.subtract(targetDirtyPrice, mc);
            BigDecimal fp = eval.dPdyRaw().multiply(scale, mc);
            if (fp.signum() == 0) {
                break;
            }
            BigDecimal dy = f.divide(fp, mc);
            BigDecimal yNext = y.subtract(dy, mc);
            if (yNext.compareTo(policy.yLo()) <= 0 || yNext.compareTo(policy.yHi()) >= 0) {
                break;
            }
            y = yNext;
            if (dy.abs().compareTo(DY_TOL) < 0) {
                break;
            }
        }

        BigDecimal reportedYield = y.setScale(policy.yieldScale(), policy.rounding());
        Kernel.Evaluation finalEval = ExactKernel.INSTANCE.evaluate(remaining, reportedYield, mc);
        BigDecimal reportedDirty = finalEval.dirtyValue().multiply(scale, mc);
        BigDecimal residualUnscaled = reportedDirty.subtract(targetDirtyPrice, mc);
        BigDecimal residual = residualUnscaled.setScale(policy.priceScale(), policy.rounding());
        BigDecimal residualRaw = residualUnscaled.setScale(16, policy.rounding());
        return new PolishOutcome(reportedYield, residual, residualRaw, finalEval);
    }

    public record PolishOutcome(
            BigDecimal reportedYield,
            BigDecimal residual,
            BigDecimal residualRaw,
            Kernel.Evaluation finalEvaluation) {
    }
}
