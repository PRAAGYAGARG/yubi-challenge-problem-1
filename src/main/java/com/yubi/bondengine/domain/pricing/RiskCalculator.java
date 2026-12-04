package com.yubi.bondengine.domain.pricing;

import com.yubi.bondengine.domain.model.RiskMetrics;
import java.math.BigDecimal;
import java.math.MathContext;

/**
 * Computes analytic duration, convexity, and DV01 from kernel derivatives (Section 6.6).
 */
public final class RiskCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal ONE_BP = new BigDecimal("0.0001");

    private RiskCalculator() {
    }

    public static RiskMetrics compute(
            BigDecimal dirtyPrice,
            BigDecimal dPdyRaw,
            BigDecimal d2Pdy2Raw,
            BigDecimal outstandingAtSettlement,
            BigDecimal yield,
            int compoundingFrequency,
            MathContext mc) {
        BigDecimal scale = HUNDRED.divide(outstandingAtSettlement, mc);
        BigDecimal dPdy = dPdyRaw.multiply(scale, mc);
        BigDecimal d2Pdy2 = d2Pdy2Raw.multiply(scale, mc);

        BigDecimal modDur = dPdy.negate().divide(dirtyPrice, mc);
        BigDecimal onePlusYm = BigDecimal.ONE.add(
                yield.divide(BigDecimal.valueOf(compoundingFrequency), mc), mc);
        BigDecimal macDur = modDur.multiply(onePlusYm, mc);
        BigDecimal convexity = d2Pdy2.divide(dirtyPrice, mc);
        BigDecimal dv01 = dPdy.negate().multiply(ONE_BP, mc);
        return new RiskMetrics(modDur, macDur, convexity, dv01);
    }
}
