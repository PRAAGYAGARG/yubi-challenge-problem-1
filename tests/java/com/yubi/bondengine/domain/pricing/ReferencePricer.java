package com.yubi.bondengine.domain.pricing;

import ch.obermuhlner.math.big.BigDecimalMath;
import com.yubi.bondengine.domain.model.CouponPeriod;
import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;

/**
 * Independent test-only reference pricer (Section 15.2): uses {@code BigDecimalMath.pow} per flow
 * with zero factorisation and zero production kernel imports.
 */
public final class ReferencePricer {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final MathContext MC = MathContext.DECIMAL128;

    private ReferencePricer() {
    }

    public static BigDecimal dirtyPrice(
            List<CouponPeriod> remainingFlows,
            List<BigDecimal> taus,
            BigDecimal yield,
            int compoundingFrequency,
            BigDecimal outstandingAtSettlement) {
        BigDecimal m = BigDecimal.valueOf(compoundingFrequency);
        BigDecimal onePlusYm = BigDecimal.ONE.add(yield.divide(m, MC), MC);
        BigDecimal v = BigDecimal.ONE.divide(onePlusYm, MC);
        BigDecimal dirtyValue = BigDecimal.ZERO;
        for (int i = 0; i < remainingFlows.size(); i++) {
            BigDecimal df = BigDecimalMath.pow(v, taus.get(i), MC);
            BigDecimal pv = remainingFlows.get(i).totalCashflow().multiply(df, MC);
            dirtyValue = dirtyValue.add(pv, MC);
        }
        return HUNDRED.multiply(dirtyValue, MC).divide(outstandingAtSettlement, MC);
    }
}
